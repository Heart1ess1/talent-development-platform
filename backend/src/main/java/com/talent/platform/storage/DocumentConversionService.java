package com.talent.platform.storage;

import com.talent.platform.common.BusinessException;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.ofdrw.converter.export.ImageExporter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * 通用文档转换与页渲染：PDF / Word / PPT / OFD / 图片 → 可渲染图片或页数。
 * 课件预览（带水印）与文件管理预览（无水印）共用这一份转换缓存与并发控制。
 */
@Service
public class DocumentConversionService {
  private static final int MAX_PREVIEW_PAGES = 500;
  private static final Duration CACHE_RETENTION = Duration.ofDays(7);
  private static final Duration OFFICE_TIMEOUT = Duration.ofSeconds(120);
  private static final int CONVERSION_LOCK_COUNT = 128;
  private static final long MAX_RENDER_PIXELS = 40_000_000L;
  private static final Set<String> PREVIEWABLE_EXTENSIONS = Set.of(
      "pdf", "doc", "docx", "ppt", "pptx", "ofd", "png", "jpg", "jpeg");

  private final FileStorageService storage;
  private final Object[] conversionLocks = new Object[CONVERSION_LOCK_COUNT];
  private final Semaphore previewSlots = new Semaphore(2, true);
  private final String cacheRoot;
  private final String officeCommand;

  @Autowired
  public DocumentConversionService(
      FileStorageService storage,
      @Value("${app.preview.cache-root:${java.io.tmpdir}/talent-preview-cache}") String cacheRoot,
      @Value("${app.preview.office-command:libreoffice}") String officeCommand) {
    this.storage = storage;
    this.cacheRoot = cacheRoot;
    this.officeCommand = officeCommand;
    for (int index = 0; index < conversionLocks.length; index++) conversionLocks[index] = new Object();
  }

  /** 单元测试与本地快速构造使用默认缓存目录。 */
  public DocumentConversionService(FileStorageService storage) {
    this(storage, Path.of(System.getProperty("java.io.tmpdir"), "talent-preview-cache").toString(), "libreoffice");
  }

  public static boolean previewable(String originalName) {
    return PREVIEWABLE_EXTENSIONS.contains(extension(originalName));
  }

  public static String extension(String name) {
    if (name == null) return "";
    int dot = name.lastIndexOf('.');
    return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
  }

  public int pageCount(String storageKey, String originalName) {
    return withPreviewSlot(() -> pageCountInternal(storageKey, originalName));
  }

  private int pageCountInternal(String storageKey, String originalName) {
    String extension = extension(originalName);
    if ("pdf".equals(extension)) return pdfPageCount(loadOriginalPdf(storageKey));
    if (isOffice(extension)) return pdfPageCount(prepareOfficePdf(storageKey, originalName));
    if ("ofd".equals(extension)) return ofdPages(storageKey, originalName).size();
    if (isImage(extension)) return 1;
    throw unsupportedFormat();
  }

  public BufferedImage pageImage(String storageKey, String originalName, int pageIndex) {
    return withPreviewSlot(() -> pageImageInternal(storageKey, originalName, pageIndex));
  }

  private BufferedImage pageImageInternal(String storageKey, String originalName, int pageIndex) {
    String extension = extension(originalName);
    if ("pdf".equals(extension)) {
      return renderPdfPage(loadOriginalPdf(storageKey), pageIndex);
    }
    if (isOffice(extension)) {
      return renderPdfPage(prepareOfficePdf(storageKey, originalName), pageIndex);
    }
    if ("ofd".equals(extension)) {
      return readCachedImage(ofdPages(storageKey, originalName), pageIndex);
    }
    if (isImage(extension)) {
      if (pageIndex != 0) throw new BusinessException(404, "文件页不存在");
      try (InputStream input = storage.load(storageKey).getInputStream()) {
        BufferedImage image = ImageIO.read(input);
        if (image == null) throw new BusinessException(400, "图片文件无法解析");
        return image;
      } catch (IOException exception) {
        throw previewFailure(exception);
      }
    }
    throw unsupportedFormat();
  }

  private Path loadOriginalPdf(String storageKey) {
    Path dir = cacheDirectory(storageKey, "pdf");
    Path pdf = dir.resolve("original.pdf");
    if (isUsableFile(pdf)) return touch(pdf);
    synchronized (conversionLock(dir)) {
      if (isUsableFile(pdf)) return touch(pdf);
      try {
        Files.createDirectories(dir);
        try (InputStream input = storage.load(storageKey).getInputStream()) {
          Files.copy(input, pdf, StandardCopyOption.REPLACE_EXISTING);
        }
        return touch(pdf);
      } catch (IOException exception) {
        throw previewFailure(exception);
      }
    }
  }

  private Path prepareOfficePdf(String storageKey, String originalName) {
    String extension = extension(originalName);
    Path dir = cacheDirectory(storageKey, extension);
    Path normalized = dir.resolve("normalized.pdf");
    if (isUsableFile(normalized)) return touch(normalized);
    synchronized (conversionLock(dir)) {
      if (isUsableFile(normalized)) return touch(normalized);
      try {
        Files.createDirectories(dir);
        Path source = dir.resolve("source." + extension);
        try (InputStream input = storage.load(storageKey).getInputStream()) {
          Files.copy(input, source, StandardCopyOption.REPLACE_EXISTING);
        }
        Path profile = dir.resolve("libreoffice-profile");
        Path log = dir.resolve("libreoffice.log");
        Files.createDirectories(profile);
        var builder = new ProcessBuilder(
            officeCommand,
            "-env:UserInstallation=" + profile.toUri(),
            "--headless", "--safe-mode", "--nologo", "--nodefault", "--norestore",
            "--nofirststartwizard", "--nolockcheck",
            "--convert-to", "pdf", "--outdir", dir.toString(), source.toString())
            .redirectErrorStream(true)
            .redirectOutput(log.toFile());
        String systemPath = builder.environment().getOrDefault("PATH", "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin");
        builder.environment().clear();
        builder.environment().put("PATH", systemPath);
        builder.environment().put("HOME", profile.toString());
        builder.environment().put("LANG", "C.UTF-8");
        var process = builder.start();
        boolean finished = process.waitFor(OFFICE_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
        if (!finished) {
          process.destroyForcibly();
          throw new IOException("office conversion timeout");
        }
        Path generated = dir.resolve("source.pdf");
        if (process.exitValue() != 0 || !isUsableFile(generated)) {
          String details = Files.exists(log) ? Files.readString(log, StandardCharsets.UTF_8) : "";
          throw new IOException("office conversion failed: " + details.substring(0, Math.min(details.length(), 1000)));
        }
        Files.move(generated, normalized, StandardCopyOption.REPLACE_EXISTING);
        Files.deleteIfExists(source);
        return touch(normalized);
      } catch (InterruptedException exception) {
        Thread.currentThread().interrupt();
        throw previewFailure(exception);
      } catch (IOException exception) {
        throw new BusinessException(500, "Office 文件转换失败，请确认文件未加密且格式完整");
      }
    }
  }

  private List<Path> ofdPages(String storageKey, String originalName) {
    Path dir = cacheDirectory(storageKey, extension(originalName));
    Path pages = dir.resolve("pages");
    Path marker = dir.resolve("complete");
    if (!Files.exists(marker)) {
      synchronized (conversionLock(dir)) {
        if (!Files.exists(marker)) exportOfd(storageKey, dir, pages, marker);
      }
    }
    touch(marker);
    try (Stream<Path> stream = Files.list(pages)) {
      List<Path> result = stream
          .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".png"))
          .sorted(Comparator.comparingInt(this::numericPageIndex))
          .toList();
      if (result.isEmpty() || result.size() > MAX_PREVIEW_PAGES) throw new IOException("invalid OFD page count");
      return result;
    } catch (IOException exception) {
      throw new BusinessException(500, "OFD 文件解析失败，请确认文件符合 OFD 标准");
    }
  }

  private void exportOfd(String storageKey, Path dir, Path pages, Path marker) {
    try {
      Files.createDirectories(pages);
      Path source = dir.resolve("source.ofd");
      try (InputStream input = storage.load(storageKey).getInputStream()) {
        Files.copy(input, source, StandardCopyOption.REPLACE_EXISTING);
      }
      try (ImageExporter exporter = new ImageExporter(source, pages, "PNG", 5d)) {
        exporter.export();
      }
      long count;
      try (Stream<Path> stream = Files.list(pages)) {
        count = stream.filter(path -> path.getFileName().toString().endsWith(".png")).count();
      }
      if (count == 0 || count > MAX_PREVIEW_PAGES) throw new IOException("invalid OFD page count");
      Files.writeString(marker, "ok", StandardCharsets.UTF_8);
      Files.deleteIfExists(source);
    } catch (Exception exception) {
      deleteRecursively(dir);
      throw new BusinessException(500, "OFD 文件解析失败，请确认文件符合 OFD 标准");
    }
  }

  private int pdfPageCount(Path pdf) {
    try (var document = PDDocument.load(pdf.toFile())) {
      int count = document.getNumberOfPages();
      if (count <= 0 || count > MAX_PREVIEW_PAGES) {
        throw new BusinessException(400, "文件页数必须在 1 到 " + MAX_PREVIEW_PAGES + " 页之间");
      }
      return count;
    } catch (BusinessException exception) {
      throw exception;
    } catch (IOException exception) {
      throw previewFailure(exception);
    }
  }

  private BufferedImage renderPdfPage(Path pdf, int pageIndex) {
    try (var document = PDDocument.load(pdf.toFile())) {
      if (pageIndex < 0 || pageIndex >= document.getNumberOfPages()) {
        throw new BusinessException(404, "文件页不存在");
      }
      var box = document.getPage(pageIndex).getCropBox();
      long pixelWidth = Math.max(1L, Math.round(box.getWidth() * 120d / 72d));
      long pixelHeight = Math.max(1L, Math.round(box.getHeight() * 120d / 72d));
      if (pixelWidth > MAX_RENDER_PIXELS / pixelHeight) {
        throw new BusinessException(400, "文件页尺寸超出安全预览限制");
      }
      return new PDFRenderer(document).renderImageWithDPI(pageIndex, 120, ImageType.RGB);
    } catch (BusinessException exception) {
      throw exception;
    } catch (IOException exception) {
      throw previewFailure(exception);
    }
  }

  private BufferedImage readCachedImage(List<Path> pages, int pageIndex) {
    if (pageIndex < 0 || pageIndex >= pages.size()) throw new BusinessException(404, "文件页不存在");
    try {
      BufferedImage image = ImageIO.read(pages.get(pageIndex).toFile());
      if (image == null) throw new IOException("invalid rendered image");
      return image;
    } catch (IOException exception) {
      throw previewFailure(exception);
    }
  }

  private Path cacheDirectory(String storageKey, String type) {
    return Path.of(cacheRoot).toAbsolutePath().normalize().resolve(hash(storageKey + "|" + type));
  }

  private Object conversionLock(Path path) {
    return conversionLocks[Math.floorMod(path.toString().hashCode(), conversionLocks.length)];
  }

  private String hash(String value) {
    try {
      byte[] bytes = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
      var result = new StringBuilder(bytes.length * 2);
      for (byte current : bytes) result.append(String.format("%02x", current));
      return result.toString();
    } catch (NoSuchAlgorithmException exception) {
      throw new IllegalStateException(exception);
    }
  }

  private Path touch(Path path) {
    try {
      Files.setLastModifiedTime(path, java.nio.file.attribute.FileTime.from(Instant.now()));
    } catch (IOException ignored) {
      // Cache age is an optimization; preview remains valid if mtime cannot be updated.
    }
    return path;
  }

  private boolean isUsableFile(Path path) {
    try {
      return Files.isRegularFile(path) && Files.size(path) > 0;
    } catch (IOException exception) {
      return false;
    }
  }

  private int numericPageIndex(Path path) {
    String name = path.getFileName().toString();
    int dot = name.lastIndexOf('.');
    try {
      return Integer.parseInt(dot < 0 ? name : name.substring(0, dot));
    } catch (NumberFormatException exception) {
      return Integer.MAX_VALUE;
    }
  }

  private boolean isImage(String extension) {
    return "png".equals(extension) || "jpg".equals(extension) || "jpeg".equals(extension);
  }

  private boolean isOffice(String extension) {
    return "doc".equals(extension) || "docx".equals(extension)
        || "ppt".equals(extension) || "pptx".equals(extension);
  }

  private BusinessException unsupportedFormat() {
    return new BusinessException(400, "该文件类型暂不支持在线预览");
  }

  private BusinessException previewFailure(Exception exception) {
    return new BusinessException(500, "文件预览生成失败");
  }

  private <T> T withPreviewSlot(Supplier<T> action) {
    boolean acquired = false;
    try {
      acquired = previewSlots.tryAcquire(1, TimeUnit.SECONDS);
      if (!acquired) throw new BusinessException(429, "预览服务繁忙，请稍后重试");
      return action.get();
    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();
      throw new BusinessException(503, "预览请求被中断");
    } finally {
      if (acquired) previewSlots.release();
    }
  }

  @Scheduled(cron = "0 43 3 * * *", zone = "Asia/Shanghai")
  public void cleanupExpiredCache() {
    Path root = Path.of(cacheRoot).toAbsolutePath().normalize();
    if (!Files.isDirectory(root)) return;
    Instant cutoff = Instant.now().minus(CACHE_RETENTION);
    try (Stream<Path> stream = Files.list(root)) {
      stream.filter(Files::isDirectory).forEach(path -> {
        try {
          Instant newest;
          try (Stream<Path> files = Files.walk(path)) {
            newest = files.map(candidate -> {
              try {
                return Files.getLastModifiedTime(candidate).toInstant();
              } catch (IOException ignored) {
                return Instant.EPOCH;
              }
            }).max(Comparator.naturalOrder()).orElse(Instant.EPOCH);
          }
          if (newest.isBefore(cutoff)) deleteRecursively(path);
        } catch (IOException ignored) {
          // Retry during the next scheduled cleanup.
        }
      });
    } catch (IOException ignored) {
      // A cache cleanup failure must not affect preview.
    }
  }

  private void deleteRecursively(Path path) {
    if (!Files.exists(path)) return;
    try (Stream<Path> stream = Files.walk(path)) {
      stream.sorted(Comparator.reverseOrder()).forEach(candidate -> {
        try {
          Files.deleteIfExists(candidate);
        } catch (IOException ignored) {
          // Best-effort cache cleanup.
        }
      });
    } catch (IOException ignored) {
      // Best-effort cache cleanup.
    }
  }
}

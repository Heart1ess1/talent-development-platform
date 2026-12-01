package com.talent.platform.file;

import com.talent.platform.common.BusinessException;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 文件管理模块的大小、格式与内容校验。限制与课件模块保持一致，额外允许表格与压缩包。
 */
@Service
public class FileValidationService {
  public static final long MAX_SIZE = 50L * 1024 * 1024;
  public static final int MAX_PDF_PAGES = 500;
  private static final int MAX_ARCHIVE_ENTRIES = 10_000;
  private static final Set<String> ALLOWED_EXTENSIONS = Set.of(
      "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "ofd", "png", "jpg", "jpeg", "zip");
  private static final byte[] OLE_MAGIC = {
      (byte) 0xd0, (byte) 0xcf, 0x11, (byte) 0xe0,
      (byte) 0xa1, (byte) 0xb1, 0x1a, (byte) 0xe1
  };

  public void validateMetadata(String originalName, long size) {
    if (size <= 0) throw new BusinessException(400, "不能上传空文件");
    if (size > MAX_SIZE) throw new BusinessException(400, "单个文件不能超过 50MB");
    String name = normalise(originalName);
    String extension = extension(name);
    if (!ALLOWED_EXTENSIONS.contains(extension)) {
      throw new BusinessException(400, "仅支持 PDF、Word、Excel、PPT、OFD、图片和 ZIP 文件");
    }
  }

  public void validateContent(String originalName, byte[] content) {
    String extension = extension(normalise(originalName));
    try {
      switch (extension) {
        case "pdf" -> {
          try (var document = PDDocument.load(content)) {
            int pages = document.getNumberOfPages();
            if (pages <= 0 || pages > MAX_PDF_PAGES) throw new IOException("invalid pdf page count");
          }
        }
        case "png", "jpg", "jpeg" -> {
          if (ImageIO.read(new ByteArrayInputStream(content)) == null) throw new IOException("invalid image");
        }
        case "doc", "ppt", "xls" -> {
          if (!startsWith(content, OLE_MAGIC)) throw new IOException("invalid legacy office document");
        }
        case "docx" -> validateZipPackage(content, "[content_types].xml", "word/document.xml");
        case "pptx" -> validateZipPackage(content, "[content_types].xml", "ppt/presentation.xml");
        case "xlsx" -> validateZipPackage(content, "[content_types].xml", "xl/workbook.xml");
        case "ofd" -> validateZipPackage(content, "ofd.xml");
        case "zip" -> validateZipPackage(content);
        default -> throw new IOException("unsupported file format");
      }
    } catch (IOException | IllegalArgumentException exception) {
      throw new BusinessException(400, "文件内容与格式不符或文件已损坏");
    }
  }

  private void validateZipPackage(byte[] content, String... requiredEntries) throws IOException {
    if (content.length < 4 || content[0] != 'P' || content[1] != 'K') {
      throw new IOException("invalid zip package");
    }
    Path temporary = Files.createTempFile("talent-managed-file-", ".zip");
    try {
      Files.write(temporary, content);
      var missing = new LinkedHashSet<String>();
      for (String entry : requiredEntries) missing.add(entry.toLowerCase(Locale.ROOT));
      try (var archive = new ZipFile(temporary.toFile())) {
        int entries = 0;
        var iterator = archive.entries();
        while (iterator.hasMoreElements()) {
          ZipEntry entry = iterator.nextElement();
          if (++entries > MAX_ARCHIVE_ENTRIES) throw new IOException("too many archive entries");
          String normalized = entry.getName().replace('\\', '/').toLowerCase(Locale.ROOT);
          while (normalized.startsWith("/")) normalized = normalized.substring(1);
          missing.remove(normalized);
        }
      }
      if (!missing.isEmpty()) throw new IOException("missing package entries: " + missing);
    } finally {
      Files.deleteIfExists(temporary);
    }
  }

  private boolean startsWith(byte[] content, byte[] magic) {
    if (content.length < magic.length) return false;
    for (int index = 0; index < magic.length; index++) {
      if (content[index] != magic[index]) return false;
    }
    return true;
  }

  private String normalise(String originalName) {
    return Optional.ofNullable(originalName).orElse("").toLowerCase(Locale.ROOT);
  }

  public static String extension(String name) {
    int dot = name == null ? -1 : name.lastIndexOf('.');
    return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
  }
}

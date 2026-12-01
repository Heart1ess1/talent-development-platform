package com.talent.platform.file;

import com.talent.platform.common.BusinessException;
import com.talent.platform.storage.DocumentConversionService;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Map;

/** 文件管理预览：不加水印，按页返回 PNG，供前端逐页查看。 */
@Service
public class ManagedFilePreviewService {
  private final ManagedFileService files;
  private final DocumentConversionService conversion;

  public ManagedFilePreviewService(ManagedFileService files, DocumentConversionService conversion) {
    this.files = files;
    this.conversion = conversion;
  }

  public Map<String, Object> info(Long fileId) {
    var file = files.requireVisible(fileId);
    String name = String.valueOf(file.get("original_name"));
    boolean previewable = DocumentConversionService.previewable(name)
        && file.get("storage_key") != null;
    if (!previewable) {
      return Map.of("previewable", false, "pageCount", 0);
    }
    int pages = conversion.pageCount(String.valueOf(file.get("storage_key")), name);
    return Map.of("previewable", true, "pageCount", pages);
  }

  public byte[] page(Long fileId, int pageNumber) {
    if (pageNumber < 1) throw new BusinessException(400, "页码无效");
    var file = files.requireVisible(fileId);
    String name = String.valueOf(file.get("original_name"));
    if (!DocumentConversionService.previewable(name) || file.get("storage_key") == null) {
      throw new BusinessException(415, "该文件类型暂不支持在线预览");
    }
    BufferedImage image = conversion.pageImage(
        String.valueOf(file.get("storage_key")), name, pageNumber - 1);
    var output = new ByteArrayOutputStream();
    try {
      ImageIO.write(image, "png", output);
      return output.toByteArray();
    } catch (IOException exception) {
      throw new BusinessException(500, "文件预览生成失败");
    }
  }
}

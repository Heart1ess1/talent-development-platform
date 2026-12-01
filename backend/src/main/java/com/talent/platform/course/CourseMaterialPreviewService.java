package com.talent.platform.course;

import com.talent.platform.common.BusinessException;
import com.talent.platform.storage.DocumentConversionService;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

/**
 * 课件安全预览：在通用转换服务之上叠加账号水印，不对外提供原文件。
 */
@Service
public class CourseMaterialPreviewService {
  private static final int FOOTER_HEIGHT = 56;

  private final DocumentConversionService conversion;

  public CourseMaterialPreviewService(DocumentConversionService conversion) {
    this.conversion = conversion;
  }

  public int pageCount(String storageKey, String originalName) {
    return conversion.pageCount(storageKey, originalName);
  }

  public byte[] renderPage(String storageKey, String originalName, int pageIndex, String watermark) {
    return encodePng(addWatermark(conversion.pageImage(storageKey, originalName, pageIndex), watermark));
  }

  private BufferedImage addWatermark(BufferedImage source, String watermark) {
    int width = source.getWidth();
    int height = source.getHeight();
    var output = new BufferedImage(width, height + FOOTER_HEIGHT, BufferedImage.TYPE_INT_RGB);
    Graphics2D graphics = output.createGraphics();
    graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    graphics.setColor(Color.WHITE);
    graphics.fillRect(0, 0, output.getWidth(), output.getHeight());
    graphics.drawImage(source, 0, 0, null);

    int fontSize = Math.max(16, Math.min(25, width / 55));
    Font font = new Font("Microsoft YaHei", Font.PLAIN, fontSize);
    graphics.setFont(font);
    graphics.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.12f));
    graphics.setColor(new Color(35, 88, 150));
    graphics.rotate(-Math.PI / 7, width / 2.0, height / 2.0);
    FontMetrics metrics = graphics.getFontMetrics();
    int stepX = Math.max(340, metrics.stringWidth(watermark) + 120);
    for (int y = -height; y < height * 2; y += 230) {
      for (int x = -width; x < width * 2; x += stepX) graphics.drawString(watermark, x, y);
    }
    graphics.rotate(Math.PI / 7, width / 2.0, height / 2.0);

    graphics.setComposite(AlphaComposite.SrcOver);
    graphics.setColor(new Color(244, 248, 253));
    graphics.fillRect(0, height, width, FOOTER_HEIGHT);
    graphics.setColor(new Color(37, 87, 145));
    graphics.setFont(font.deriveFont(Font.BOLD));
    String footer = "内部培训资料 · " + watermark + " · 请勿外传";
    int textWidth = graphics.getFontMetrics().stringWidth(footer);
    graphics.drawString(footer, Math.max(16, (width - textWidth) / 2), height + 36);
    graphics.dispose();
    return output;
  }

  private byte[] encodePng(BufferedImage image) {
    var output = new ByteArrayOutputStream();
    try {
      ImageIO.write(image, "png", output);
      return output.toByteArray();
    } catch (IOException exception) {
      throw new BusinessException(500, "课件预览生成失败");
    }
  }
}

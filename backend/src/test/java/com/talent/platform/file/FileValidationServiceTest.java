package com.talent.platform.file;

import com.talent.platform.common.BusinessException;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileValidationServiceTest {
  private final FileValidationService service = new FileValidationService();

  @Test
  void rejectsOversizedFile() {
    assertThatThrownBy(() -> service.validateMetadata("手册.pdf", FileValidationService.MAX_SIZE + 1))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("50MB");
  }

  @Test
  void rejectsUnsupportedExtension() {
    assertThatThrownBy(() -> service.validateMetadata("脚本.exe", 1024))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("仅支持");
  }

  @Test
  void acceptsRealPdf() throws IOException {
    assertThatCode(() -> service.validateContent("手册.pdf", pdfBytes()))
        .doesNotThrowAnyException();
  }

  @Test
  void rejectsDisguisedPdf() {
    assertThatThrownBy(() -> service.validateContent("手册.pdf", "not a pdf".getBytes()))
        .isInstanceOf(BusinessException.class);
  }

  @Test
  void acceptsDocxPackage() throws IOException {
    assertThatCode(() -> service.validateContent("材料.docx",
        zipBytes("[Content_Types].xml", "word/document.xml"))).doesNotThrowAnyException();
  }

  @Test
  void rejectsDocxMissingDocumentPart() throws IOException {
    assertThatThrownBy(() -> service.validateContent("材料.docx",
        zipBytes("[Content_Types].xml"))).isInstanceOf(BusinessException.class);
  }

  @Test
  void acceptsPngImage() throws IOException {
    assertThatCode(() -> service.validateContent("示意图.png", pngBytes()))
        .doesNotThrowAnyException();
  }

  @Test
  void rejectsBrokenImage() {
    assertThatThrownBy(() -> service.validateContent("示意图.png", new byte[]{1, 2, 3}))
        .isInstanceOf(BusinessException.class);
  }

  private byte[] pdfBytes() throws IOException {
    try (var document = new PDDocument(); var output = new ByteArrayOutputStream()) {
      document.addPage(new PDPage());
      document.save(output);
      return output.toByteArray();
    }
  }

  private byte[] pngBytes() throws IOException {
    var image = new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB);
    var output = new ByteArrayOutputStream();
    ImageIO.write(image, "png", output);
    return output.toByteArray();
  }

  private byte[] zipBytes(String... entries) throws IOException {
    var output = new ByteArrayOutputStream();
    try (var zip = new ZipOutputStream(output)) {
      for (String entry : entries) {
        zip.putNextEntry(new ZipEntry(entry));
        zip.write("ok".getBytes());
        zip.closeEntry();
      }
    }
    return output.toByteArray();
  }
}

package life.fmy.documents;

import life.fmy.shared.ApplicationError;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;

@Component
final class PdfTextExtractor {
  String text(byte[] bytes) {
    try (var pdf = Loader.loadPDF(bytes)) {
      return new PDFTextStripper().getText(pdf);
    } catch (java.io.IOException e) {
      throw ApplicationError.bad("Choose a readable, unencrypted PDF");
    }
  }
}

package life.fmy.documents;

import static j2html.TagCreator.*;
import static life.fmy.platform.web.PilotPage.*;

import io.github.wimdeblauwe.htmx.spring.boot.mvc.HtmxRequest;
import java.util.*;
import life.fmy.platform.web.PilotPage;
import org.springframework.http.*;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.View;

@Controller
@RequestMapping("/documents/{id}")
class DocumentController {
  final Documents documents;

  DocumentController(Documents documents) {
    this.documents = documents;
  }

  @GetMapping(produces = "text/html")
  @ResponseBody
  String page(@PathVariable long id, CsrfToken csrf) {
    var t = documents.header(id);
    String path = "/documents/" + id;
    boolean open = "open".equals(t.state());
    var content =
        div(
            a("← Attachments").withHref("/tasks/" + id + "?tab=attachments").withClass("back"),
            h1("Documents and excerpts"),
            p(t.original()));
    if (open)
      content.with(
          post(path + "/upload", csrf)
              .attr("enctype", "multipart/form-data")
              .with(
                  hidden("rev", t.revision()),
                  label(
                      text("Original PDF (up to 8 MB)"),
                      input()
                          .isRequired()
                          .withType("file")
                          .attr("accept", "application/pdf")
                          .withName("file")),
                  button("Save privately")));
    var attached = documents.list(id);
    if (attached.isEmpty()) content.with(p("No documents attached yet.").withClass("empty"));
    for (var e : attached) {
      String base = path + "/" + e.id();
      content.with(
          h2(e.filename()),
          a("Download original").withHref(base + "/file"),
          details(summary("Extracted text"), pre(e.text())).attr("open"));
      if (open)
        content.with(
            post(base + "/excerpt", csrf)
                .with(
                    hidden("rev", t.revision()),
                    label(
                        text("Paste selected passages here, or transcribe a scan"),
                        textarea()
                            .isRequired()
                            .attr("maxlength", "32000")
                            .attr("rows", "5")
                            .withName("text")),
                    privacy("priv", "Keep excerpt private from AI"),
                    button("Save excerpt")));
    }
    return PilotPage.page("Documents and excerpts", content);
  }

  @PostMapping("/upload")
  View upload(
      HtmxRequest hx,
      @PathVariable long id,
      @RequestParam MultipartFile file,
      @RequestParam int rev,
      @RequestParam String key)
      throws Exception {
    documents.upload(
        id,
        rev,
        key,
        Objects.toString(file.getOriginalFilename(), "attachment.pdf"),
        file.getBytes());
    return redirect(hx, "/documents/" + id);
  }

  @PostMapping("/{doc}/excerpt")
  View excerpt(
      HtmxRequest hx,
      @PathVariable long id,
      @PathVariable long doc,
      @RequestParam String text,
      @RequestParam(defaultValue = "false") boolean priv,
      @RequestParam int rev,
      @RequestParam String key) {
    documents.excerpt(id, doc, rev, key, text, priv);
    return redirect(hx, "/documents/" + id);
  }

  @GetMapping("/{doc}/file")
  ResponseEntity<byte[]> file(@PathVariable long id, @PathVariable long doc) {
    var file = documents.file(id, doc);
    if (file.isEmpty()) return ResponseEntity.notFound().build();
    return ResponseEntity.ok()
        .contentType(MediaType.APPLICATION_PDF)
        .header("Content-Disposition", "attachment; filename=document.pdf")
        .body(file.get());
  }
}

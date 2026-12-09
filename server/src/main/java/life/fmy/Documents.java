package life.fmy;

import java.util.*;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.http.*;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.util.HtmlUtils;

@Controller
@RequestMapping("/documents/{id}")
public class Documents {
  final Tasks tasks;

  Documents(Tasks tasks) {
    this.tasks = tasks;
  }

  static String esc(Object value) {
    return HtmlUtils.htmlEscape(Objects.toString(value, ""));
  }

  static String hidden(String k, Object v) {
    return "<input type='hidden' name='" + k + "' value='" + esc(v) + "'>";
  }

  String fields(CsrfToken token, Map<String, Object> t) {
    return hidden(token.getParameterName(), token.getToken())
        + hidden("rev", t.get("revision"))
        + hidden("key", UUID.randomUUID());
  }

  @GetMapping(produces = "text/html")
  @ResponseBody
  String page(@PathVariable long id, CsrfToken csrf) {
    var t = tasks.task(id);
    String path = "/documents/" + id;
    boolean open = "open".equals(t.get("state"));
    var html =
        new StringBuilder(
            "<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width,"
                + " initial-scale=1'><title>Task"
                + " documents</title><style>body{max-width:48rem;margin:2rem auto;padding:0"
                + " 1rem;font:1rem/1.5"
                + " system-ui;color:#153d2c}textarea{width:100%}form,details{margin:1rem"
                + " 0}button,input{padding:.5rem}pre{white-space:pre-wrap}</style><a href='/'>Back"
                + " to tasks</a><h1>"
                + esc(t.get("goal"))
                + "</h1>");
    if (open)
      html.append(
          "<form method='post' enctype='multipart/form-data' action='"
              + path
              + "/upload'>"
              + fields(csrf, t)
              + "<label>Original PDF (up to 8 MB) <input required type=file"
              + " accept='application/pdf' name=file></label><button>Save"
              + " privately</button></form>");
    for (var e :
        tasks
            .jdbc()
            .queryForList(
                "select id,filename,text from evidence where task=? and file is not null order by"
                    + " id",
                id)) {
      String base = path + "/" + e.get("id");
      html.append(
          "<h2>"
              + esc(e.get("filename"))
              + "</h2><a href='"
              + base
              + "/file'>Download original</a><details open><summary>Extracted text</summary><pre>"
              + esc(e.get("text"))
              + "</pre></details>");
      if (open)
        html.append(
            "<form method=post action='"
                + base
                + "/excerpt'>"
                + fields(csrf, t)
                + "<label>Paste selected passages here, or transcribe a scan<textarea required"
                + " maxlength=32000 rows=5 name=text></textarea></label><label><input type=checkbox"
                + " name=priv value=true>Keep excerpt private from AI</label> <button>Save"
                + " excerpt</button></form>");
    }
    return html.toString();
  }

  void check(long id, int rev) {
    var t = tasks.task(id);
    if (tasks.revision(t) != rev || !"open".equals(t.get("state"))) throw Tasks.conflict();
  }

  @Transactional
  @PostMapping("/upload")
  String upload(
      @PathVariable long id,
      @RequestParam MultipartFile file,
      @RequestParam int rev,
      @RequestParam String key)
      throws Exception {
    byte[] bytes = file.getBytes();
    String name = Objects.toString(file.getOriginalFilename(), "attachment.pdf");
    String hash =
        Api.digest(
            "upload",
            Long.toString(id),
            Integer.toString(rev),
            name,
            HexFormat.of()
                .formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes)));
    if (tasks.replay(key, hash) == null) {
      check(id, rev);
      String text;
      try (var pdf = Loader.loadPDF(bytes)) {
        text = new PDFTextStripper().getText(pdf);
      } catch (java.io.IOException e) {
        throw Tasks.bad("Choose a readable, unencrypted PDF");
      }
      tasks
          .jdbc()
          .update(
              "insert into evidence(task,text,private,file,filename) values(?,?,1,?,?)",
              id,
              text,
              bytes,
              name);
      tasks.advance(id, rev, "Attached private PDF · " + name, key, hash, true);
    }
    return "redirect:/documents/" + id;
  }

  @Transactional
  @PostMapping("/{doc}/excerpt")
  String excerpt(
      @PathVariable long id,
      @PathVariable long doc,
      @RequestParam String text,
      @RequestParam(defaultValue = "false") boolean priv,
      @RequestParam int rev,
      @RequestParam String key) {
    text = Tasks.required(Map.of("text", text), "text");
    String hash = Api.digest("excerpt", "" + id, "" + rev, "" + doc, text, "" + priv);
    if (tasks.replay(key, hash) == null) {
      check(id, rev);
      if (tasks
              .jdbc()
              .update(
                  "insert into evidence(task,text,private,parent) select task,?,?,id from evidence"
                      + " where task=? and id=? and file is not null",
                  text,
                  priv ? 1 : 0,
                  id,
                  doc)
          != 1) throw Tasks.bad("Unknown document");
      tasks.advance(id, rev, "Saved document excerpt", key, hash, true);
    }
    return "redirect:/documents/" + id;
  }

  @GetMapping("/{doc}/file")
  ResponseEntity<byte[]> file(@PathVariable long id, @PathVariable long doc) {
    var files =
        tasks
            .jdbc()
            .queryForList(
                "select file from evidence where task=? and id=? and file is not null", id, doc);
    if (files.isEmpty()) return ResponseEntity.notFound().build();
    return ResponseEntity.ok()
        .contentType(MediaType.APPLICATION_PDF)
        .header("Content-Disposition", "attachment; filename=document.pdf")
        .body((byte[]) files.get(0).get("file"));
  }
}

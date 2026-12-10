package life.fmy;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;

@Controller
class PilotPage {
  static StringBuilder start(String title) {
    var page =
        new StringBuilder(
            """
            <!doctype html><html lang="en"><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <link rel="stylesheet" href="/pilot.css"><title>\
            """);
    page.append(Documents.esc(title))
        .append(
            """
             · whenigetamo</title></head><body><header><div class="frame brand">
            <img src="/fmy-mark.png" width="40" height="32" alt="">whenigetamo</div></header>
            <main class="frame"><section class="sheet">
            """);
    page.append("<a class='back' href='/'>← Task list</a>");
    return page;
  }

  static String finish(StringBuilder page) {
    return page.append("</section></main></body></html>").toString();
  }

  @GetMapping("/login")
  String taskList() {
    return "redirect:/";
  }
}

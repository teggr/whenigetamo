package life.fmy;

import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;

@Controller
class PilotPage {
  static StringBuilder start(String title, boolean backToList) {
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
    if (backToList) page.append("<a class='back' href='/'>← Task list</a>");
    return page;
  }

  static String finish(StringBuilder page) {
    return page.append("</section></main></body></html>").toString();
  }

  @GetMapping(value = "/login", produces = "text/html")
  @ResponseBody
  String login(
      CsrfToken csrf,
      @RequestParam(required = false) String error,
      @RequestParam(required = false) String logout) {
    var page = start("Sign in", false);
    page.append("<h1>Sign in</h1>");
    if (error != null)
      page.append("<p role='alert'>Check your username and password and try again.</p>");
    if (logout != null) page.append("<p role='status'>You have signed out.</p>");
    page.append("<form method='post' action='/login'>")
        .append(Documents.hidden(csrf.getParameterName(), csrf.getToken()))
        .append(
            """
            <label>Username<input name="username" autocomplete="username" required autofocus></label>
            <label>Password<input type="password" name="password" autocomplete="current-password" required></label>
            <button type="submit">Sign in</button></form>
            """);
    return finish(page);
  }
}

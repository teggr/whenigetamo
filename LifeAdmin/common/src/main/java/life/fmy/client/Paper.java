package life.fmy.client;

import static com.codename1.ui.CN.*;

import com.codename1.components.SpanLabel;
import com.codename1.ui.*;
import com.codename1.ui.layouts.*;
import com.codename1.ui.plaf.*;
import java.util.HashMap;
import java.util.Map;

/** Shared typography, surfaces and spacing for the two pilot views. */
final class Paper {
  static final int INK = 0x202e27,
      GREEN = 0x254b38,
      MUTED = 0x53665a,
      LINE = 0xd7dbd1,
      PAGE = 0xf7f6f0,
      HEADER = 0xfcfbf6,
      PAPER = 0xfffefa,
      SAGE = 0xedf2e7,
      AMBER = 0xf6efdb;
  static final Map<String, Font> fonts = new HashMap<>();

  static float scale() {
    return Float.parseFloat(getProperty("browser.window.devicePixelRatio", "1"));
  }

  static int px(int n) {
    return Math.round(scale() * n);
  }

  static boolean compact() {
    return getDisplayWidth() < px(700);
  }

  static int inset() {
    return Math.max(px(compact() ? 12 : 38), (getDisplayWidth() - px(1190)) / 2);
  }

  static Font font(int size, boolean bold, boolean serif) {
    String key = size + "/" + bold + "/" + serif + "/" + scale();
    Font result = fonts.get(key);
    if (result == null) {
      Font face =
          serif
              ? Font.createTrueTypeFont(
                  bold ? "EditorialBold" : "Editorial",
                  "LiberationSerif-" + (bold ? "Bold" : "Regular") + ".ttf")
              : Font.createTrueTypeFont(
                  bold ? "PilotSansBold" : "PilotSans",
                  "LiberationSans-" + (bold ? "Bold" : "Regular") + ".ttf");
      result = face.derive(px(size), bold ? Font.STYLE_BOLD : Font.STYLE_PLAIN);
      fonts.put(key, result);
    }
    return result;
  }

  static void reset(Component c) {
    c.setUIID("PilotSurface");
    Style s = c.getAllStyles();
    s.setBorder(Border.createEmpty());
    s.setBackgroundType(Style.BACKGROUND_NONE);
    s.setBgTransparency(0);
    s.setPaddingUnit(Style.UNIT_TYPE_PIXELS);
    s.setMarginUnit(Style.UNIT_TYPE_PIXELS);
    s.setPadding(0, 0, 0, 0);
    s.setMargin(0, 0, 0, 0);
    s.setFgColor(INK);
    s.setFont(font(15, false, false));
  }

  static void pad(Component c, int top, int bottom, int sides) {
    c.getAllStyles().setPadding(px(top), px(bottom), px(sides), px(sides));
  }

  static void fill(Component c, int color) {
    c.getAllStyles().setBgColor(color);
    c.getAllStyles().setBgTransparency(255);
  }

  static void surface(Component c, int color, int outline, int radius) {
    fill(c, color);
    c.getAllStyles()
        .setBorder(
            RoundRectBorder.create()
                .cornerRadius((float) px(radius) / convertToPixels(1f))
                .stroke(px(1), false)
                .strokeColor(outline)
                .strokeOpacity(255));
  }

  static Label overline(String text) {
    Label l = label(text, 11, true, false, INK);
    l.getAllStyles()
        .setFont(
            Font.createTrueTypeFont("PilotMono", "LiberationMono-Bold.ttf")
                .derive(px(11), Font.STYLE_BOLD));
    return l;
  }

  static Container col() {
    Container c = new Container(BoxLayout.y());
    reset(c);
    return c;
  }

  static Container bar(Component... children) {
    Container c = FlowLayout.encloseLeftMiddle(children);
    reset(c);
    return c;
  }

  static Container split(Component left, Component right) {
    Container c = BorderLayout.centerEastWest(left, right, null);
    reset(c);
    return c;
  }

  static Label label(String text, int size, boolean bold, boolean serif, int color) {
    Label l = new Label(text);
    reset(l);
    l.getAllStyles().setFont(font(size, bold, serif));
    l.getAllStyles().setFgColor(color);
    return l;
  }

  static Component wrap(String text, int size, boolean bold, boolean serif, int color) {
    SpanLabel s = new SpanLabel(text);
    reset(s);
    reset(s.getTextComponent());
    s.getTextAllStyles().setFont(font(size, bold, serif));
    s.getTextAllStyles().setFgColor(color);
    return s;
  }

  static Button control(String text, boolean primary, Runnable action) {
    Button b = new Button(text);
    reset(b);
    surface(b, primary ? GREEN : PAPER, primary ? GREEN : 0xbfc9b9, 6);
    b.getAllStyles().setFgColor(primary ? 0xffffff : GREEN);
    pad(b, 12, 12, 13);
    b.addActionListener(e -> action.run());
    return b;
  }

  static Container line() {
    Container c = col();
    fill(c, LINE);
    c.setPreferredH(px(1));
    return c;
  }

  static Container spaced(Component... children) {
    Container c = bar();
    for (Component child : children) {
      child.getAllStyles().setMarginRight(px(6));
      c.add(child);
    }
    return c;
  }

  static void field(TextField t) {
    reset(t);
    surface(t, PAPER, 0xbfc9b9, 6);
    pad(t, 12, 12, 10);
  }

  static Container header(Component tools) {
    Container mark = bar();
    try {
      Label image = new Label(Image.createImage("/fmy-mark.png").scaled(px(40), px(32)));
      reset(image);
      image.getAllStyles().setMarginRight(px(11));
      mark.add(image);
    } catch (java.io.IOException ignored) {
    }
    mark.add(label("whenigetamo", 30, true, true, INK));
    Container top = col();
    fill(top, HEADER);
    if (compact() && tools != null) tools.getAllStyles().setMarginTop(px(7));
    Container inside =
        tools == null ? mark : compact() ? BoxLayout.encloseY(mark, tools) : split(mark, tools);
    pad(inside, compact() ? 12 : 22, compact() ? 12 : 22, 0);
    inside.getAllStyles().setPaddingLeft(inset());
    inside.getAllStyles().setPaddingRight(inset());
    top.add(inside);
    top.add(line());
    return top;
  }

  static Form screen() {
    Form f = new Form(new BorderLayout());
    f.getToolbar().setHidden(true);
    reset(f.getContentPane());
    fill(f.getContentPane(), PAGE);
    return f;
  }

  static Container body(Form f, Component tools) {
    f.add(BorderLayout.NORTH, header(tools));
    Container body = col();
    body.setScrollableY(true);
    body.setScrollVisible(false);
    body.setTensileDragEnabled(false);
    pad(body, 20, 20, 0);
    body.getAllStyles().setPaddingLeft(inset());
    body.getAllStyles().setPaddingRight(inset());
    f.add(BorderLayout.CENTER, body);
    return body;
  }

  static Container sheet(Container body) {
    Container c = col();
    surface(c, PAPER, LINE, 14);
    pad(c, 1, 1, 1);
    body.add(c);
    return c;
  }
}

package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.ui.Style;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.List;

/**
 * A pocket calculator: four operations, sign, percent. Mouse or keyboard. On the open Duo what was worked out is
 * listed on the left of the keys.
 */
public class CalculatorApp extends App {
    private static final String[][] KEYS = {
            {"AC", "±", "%", "÷"},
            {"7", "8", "9", "×"},
            {"4", "5", "6", "−"},
            {"1", "2", "3", "+"},
            {"0", "", ",", "="},
    };
    private static final float CELL = 46, R = 20, TOP = Phone.H - 5 * CELL - 22;
    private static final int HISTORY = 9;

    private String display = "0";
    private BigDecimal acc;
    private String op;
    private boolean fresh = true;
    /** What "=" has worked out, the newest first: the sum and its result. */
    private final List<String[]> history = new ArrayList<>();

    public CalculatorApp() {
        super("calculator");
    }

    @Override
    public boolean dark() {
        return !Style.android();
    }

    @Override
    public int background() {
        return Style.android() ? Style.page() : 0xFF000000;
    }

    /** Where the pad's column starts on the open Duo: in the middle of the right half. */
    private static float padLeft() {
        return (Phone.W * 1.5f - Phone.COL) / 2f;
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        if (Ui.broad()) {
            float x = padLeft();
            drawHistory(g, Phone.W / 2f);
            Ui.column(g, x, Phone.COL, () -> drawPad(g, mx - x, my));
        } else {
            drawPad(g, mx, my);
        }
    }

    /** The left half of the open Duo, filled from the bottom up. */
    private void drawHistory(GuiGraphicsExtractor g, float width) {
        Draw.roundRect(g, 14, 40, width - 28, Phone.H - 56, 14, 0xFF1C1C1E);
        float y = Phone.H - 58;
        for (String[] done : history) {
            Draw.right(g, Draw.fit(done[0], width - 56), width - 28, y, Ui.SECONDARY);
            Draw.right(g, "= " + done[1], width - 28, y + 13, 0xFFFFFFFF);
            y -= 40;
        }
    }

    private void drawPad(GuiGraphicsExtractor g, double mx, double my) {
        String shown = display.replace('.', ',');
        float scale = 4;
        while (scale > 1.5f && Draw.font().width(shown) * scale > Phone.W - 32) scale -= 0.5f;
        Draw.text(g, shown, Phone.W - 18 - Draw.font().width(shown) * scale, TOP - 12 - 8 * scale, scale,
                Style.android() ? Style.text() : 0xFFFFFFFF);

        for (int row = 0; row < 5; row++) {
            for (int col = 0; col < 4; col++) {
                String key = KEYS[row][col];
                if (key.isEmpty()) continue;
                float cx = cx(col), cy = TOP + row * CELL + CELL / 2;
                boolean wide = key.equals("0");
                boolean hover = wide ? Draw.inside(mx, my, cx - R, cy - R, CELL + 2 * R, 2 * R)
                        : Math.hypot(mx - cx, my - cy) <= R;
                int bg, fg = 0xFFFFFFFF;
                if (Style.android()) {
                    boolean active = key.equals(op) && fresh;
                    int[] look = android(key, col == 3, row == 0, active);
                    bg = look[0];
                    fg = look[1];
                } else if (col == 3) {
                    boolean active = key.equals(op) && fresh;
                    bg = active ? 0xFFFFFFFF : 0xFFFF9F0A;
                    if (active) fg = 0xFFFF9F0A;
                } else if (row == 0) {
                    bg = 0xFFA5A5A5;
                    fg = 0xFF000000;
                } else {
                    bg = 0xFF333333;
                }
                if (hover) bg = Draw.mix(bg, Style.android() ? 0xFF000000 : 0xFFFFFFFF, Style.android() ? 0.08f : 0.25f);
                if (row == 0 && col == 0 && !display.equals("0")) key = "C";
                if (wide) {
                    Draw.roundRect(g, cx - R, cy - R, CELL + 2 * R, 2 * R, R, bg);
                    Draw.text(g, key, cx - 6, cy - 7, 2, fg);
                } else {
                    Draw.circle(g, cx, cy, R, bg);
                    Draw.centered(g, key, cx, cy - 7, 2, fg);
                }
            }
        }
    }

    /**
     * A key's fill and ink on Android: a Goozle's are tints of the wallpaper's colour, a Samsuzh's white with
     * green operations. The chosen operation is turned inside out.
     */
    private static int[] android(String key, boolean operation, boolean top, boolean chosen) {
        boolean goozle = Style.look() == Style.Look.GOOZLE;
        int strong = goozle ? Style.accent() : 0xFF2E9B4E;
        if (key.equals("=")) return new int[]{strong, 0xFFFFFFFF};
        if (operation) {
            int soft = goozle ? Draw.mix(Style.accent(), 0xFFFFFFFF, 0.72f) : 0xFFFFFFFF;
            return chosen ? new int[]{strong, 0xFFFFFFFF} : new int[]{soft, goozle ? 0xFF1D1B20 : strong};
        }
        if (top) {
            return new int[]{goozle ? Draw.mix(Style.accent(), 0xFFFFFFFF, 0.6f) : 0xFFFFFFFF,
                    goozle ? 0xFF1D1B20 : key.equals("AC") ? 0xFFE0552B : strong};
        }
        return new int[]{goozle ? Style.cardColor() : 0xFFFFFFFF, Style.text()};
    }

    private static float cx(int col) {
        return (Phone.W - 4 * CELL) / 2f + col * CELL + CELL / 2;
    }

    @Override
    public boolean click(double mx, double my) {
        if (!Ui.broad()) return clickPad(mx, my);
        float x = padLeft();
        boolean[] done = new boolean[1];
        Ui.column(Phone.COL, () -> done[0] = clickPad(mx - x, my));
        return done[0];
    }

    private boolean clickPad(double mx, double my) {
        for (int row = 0; row < 5; row++) {
            for (int col = 0; col < 4; col++) {
                String key = KEYS[row][col];
                if (key.isEmpty()) continue;
                float cx = cx(col), cy = TOP + row * CELL + CELL / 2;
                boolean hit = key.equals("0") ? Draw.inside(mx, my, cx - R, cy - R, CELL + 2 * R, 2 * R)
                        : Math.hypot(mx - cx, my - cy) <= R;
                if (hit) {
                    press(key);
                    phone.click();
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public boolean chr(CharacterEvent event) {
        String c = event.codepointAsString();
        switch (c) {
            case "*" -> c = "×";
            case "/" -> c = "÷";
            case "-" -> c = "−";
            case "." -> c = ",";
            default -> {
            }
        }
        if ("0123456789+×÷−,=%".contains(c)) {
            press(c);
            return true;
        }
        return false;
    }

    @Override
    public boolean key(KeyEvent event) {
        if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) {
            press("=");
            return true;
        }
        if (event.key() == InputConstants.KEY_BACKSPACE) {
            if (!fresh && display.length() > 1) display = display.substring(0, display.length() - 1);
            else display = "0";
            return true;
        }
        return false;
    }

    void press(String key) {
        switch (key) {
            case "AC" -> {
                if (!display.equals("0")) display = "0";
                else {
                    acc = null;
                    op = null;
                }
                fresh = true;
            }
            case "±" -> display = display.startsWith("-") ? display.substring(1) : display.equals("0") ? "0" : "-" + display;
            case "%" -> display = format(value().divide(BigDecimal.valueOf(100), MathContext.DECIMAL64));
            case "," -> {
                if (fresh) {
                    display = "0.";
                    fresh = false;
                } else if (!display.contains(".")) display += ".";
            }
            case "+", "−", "×", "÷" -> {
                if (op != null && !fresh) compute();
                acc = value();
                op = key;
                fresh = true;
            }
            case "=" -> {
                if (op != null && acc != null) {
                    String sum = (format(acc) + " " + op + " " + format(value())).replace('.', ',');
                    compute();
                    if (acc != null) remember(sum, display.replace('.', ',')); // not a division by zero
                }
                op = null;
                fresh = true;
            }
            default -> { // digit
                if (fresh || display.equals("0")) display = key;
                else if (display.replace("-", "").replace(".", "").length() < 12) display += key;
                fresh = false;
            }
        }
    }

    private void remember(String sum, String result) {
        history.addFirst(new String[]{sum, result});
        if (history.size() > HISTORY) history.removeLast();
    }

    private void compute() {
        if (acc == null) return;
        BigDecimal b = value();
        BigDecimal r;
        switch (op) {
            case "+" -> r = acc.add(b);
            case "−" -> r = acc.subtract(b);
            case "×" -> r = acc.multiply(b);
            default -> {
                if (b.signum() == 0) {
                    display = tr("uphone.calc.error");
                    acc = null;
                    return;
                }
                r = acc.divide(b, MathContext.DECIMAL64);
            }
        }
        display = format(r);
        acc = r;
    }

    private BigDecimal value() {
        try {
            return new BigDecimal(display);
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }

    private static String format(BigDecimal v) {
        BigDecimal r = v.round(new MathContext(10)).stripTrailingZeros();
        String s = r.abs().compareTo(new BigDecimal("1e12")) >= 0 ? r.toString() : r.toPlainString();
        return s.equals("-0") ? "0" : s;
    }

    String display() {
        return display;
    }
}

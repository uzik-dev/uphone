package dev.vlads.uphone.apps;

import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import org.joml.Matrix3x2fStack;

/** A compass dial that turns with the player, the heading and the coordinates, side by side on the open Duo. */
public class CompassApp extends App {
    private static final float CY = 190, RADIUS = 76;

    public CompassApp() {
        super("compass");
    }

    @Override
    public boolean dark() {
        return true;
    }

    @Override
    public int background() {
        return 0xFF000000;
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        // Minecraft yaw: 0 is south, 90 west. Compass heading: 0 is north, 90 east.
        float heading = (float) Math.floorMod(Math.round(mc.player.getYRot() + 180), 360);
        if (Ui.broad()) {
            int half = Phone.W / 2;
            Ui.column(g, 0, half, () -> {
                g.pose().translate(0, 28);
                dial(g, heading);
            });
            Ui.column(g, half, half, () -> {
                g.pose().translate(0, -108);
                readout(g, heading);
            });
        } else {
            dial(g, heading);
            readout(g, heading);
        }
    }

    private void dial(GuiGraphicsExtractor g, float heading) {
        float cx = Phone.W / 2f;
        Matrix3x2fStack pose = g.pose();

        for (int deg = 0; deg < 360; deg += 6) {
            boolean major = deg % 30 == 0;
            pose.pushMatrix();
            pose.translate(cx, CY);
            pose.rotate((float) Math.toRadians(deg - heading));
            Draw.rect(g, -0.6f, -RADIUS, 1.2f, major ? 9 : 5, deg == 0 ? 0xFFFF453A : major ? 0xFFFFFFFF : Ui.SECONDARY);
            pose.popMatrix();
        }
        String[] letters = {tr("uphone.compass.n"), tr("uphone.compass.e"), tr("uphone.compass.s"), tr("uphone.compass.w")};
        for (int i = 0; i < 4; i++) {
            double a = Math.toRadians(i * 90 - heading);
            float x = cx + (float) Math.sin(a) * (RADIUS - 22), y = CY - (float) Math.cos(a) * (RADIUS - 22);
            Draw.centered(g, letters[i], x, y - 6, 1.5f, i == 0 ? 0xFFFF453A : 0xFFFFFFFF);
        }
        for (int deg = 30; deg < 360; deg += 30) {
            if (deg % 90 == 0) continue;
            double a = Math.toRadians(deg - heading);
            float x = cx + (float) Math.sin(a) * (RADIUS + 12), y = CY - (float) Math.cos(a) * (RADIUS + 12);
            Draw.centered(g, String.valueOf(deg), x, y - 3, Ui.SECONDARY);
        }
        // Fixed marker at the top and a cross in the middle.
        Draw.roundRect(g, cx - 1, CY - RADIUS - 14, 2, 12, 1, 0xFFFFFFFF);
        Draw.rect(g, cx - 10, CY - 0.5f, 20, 1, 0x88FFFFFF);
        Draw.rect(g, cx - 0.5f, CY - 10, 1, 20, 0x88FFFFFF);
    }

    private void readout(GuiGraphicsExtractor g, float heading) {
        Minecraft mc = Minecraft.getInstance();
        float cx = Phone.W / 2f;

        String dir = tr("uphone.compass.dir." + (int) (Math.floorMod(Math.round(heading / 45f), 8)));
        Draw.centered(g, Math.round(heading) + "° " + dir, cx, 300, 3, 0xFFFFFFFF);

        BlockPos p = mc.player.blockPosition();
        Draw.centered(g, "X " + p.getX() + "   Y " + p.getY() + "   Z " + p.getZ(), cx, 336, 0xFFFFFFFF);
        String dim = mc.level == null ? "" : mc.level.dimension().identifier().getPath();
        Draw.centered(g, tr("uphone.compass.dim." + dim), cx, 352, Ui.SECONDARY);
    }
}

package dev.vlads.uphone.apps;

import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import org.joml.Matrix3x2fStack;

/** A compass dial that turns with the player, the heading and the coordinates. */
public class CompassApp extends App {
    private static final float CX = Phone.W / 2f, CY = 190, RADIUS = 76;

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
        Matrix3x2fStack pose = g.pose();

        for (int deg = 0; deg < 360; deg += 6) {
            boolean major = deg % 30 == 0;
            pose.pushMatrix();
            pose.translate(CX, CY);
            pose.rotate((float) Math.toRadians(deg - heading));
            Draw.rect(g, -0.6f, -RADIUS, 1.2f, major ? 9 : 5, deg == 0 ? 0xFFFF453A : major ? 0xFFFFFFFF : 0xFF8A8A8E);
            pose.popMatrix();
        }
        String[] letters = {tr("uphone.compass.n"), tr("uphone.compass.e"), tr("uphone.compass.s"), tr("uphone.compass.w")};
        for (int i = 0; i < 4; i++) {
            double a = Math.toRadians(i * 90 - heading);
            float x = CX + (float) Math.sin(a) * (RADIUS - 22), y = CY - (float) Math.cos(a) * (RADIUS - 22);
            Draw.centered(g, letters[i], x, y - 6, 1.5f, i == 0 ? 0xFFFF453A : 0xFFFFFFFF);
        }
        for (int deg = 30; deg < 360; deg += 30) {
            if (deg % 90 == 0) continue;
            double a = Math.toRadians(deg - heading);
            float x = CX + (float) Math.sin(a) * (RADIUS + 12), y = CY - (float) Math.cos(a) * (RADIUS + 12);
            Draw.centered(g, String.valueOf(deg), x, y - 3, 0xFF8A8A8E);
        }
        // Fixed marker at the top and a cross in the middle.
        Draw.roundRect(g, CX - 1, CY - RADIUS - 14, 2, 12, 1, 0xFFFFFFFF);
        Draw.rect(g, CX - 10, CY - 0.5f, 20, 1, 0x88FFFFFF);
        Draw.rect(g, CX - 0.5f, CY - 10, 1, 20, 0x88FFFFFF);

        String dir = tr("uphone.compass.dir." + (int) (Math.floorMod(Math.round(heading / 45f), 8)));
        Draw.centered(g, Math.round(heading) + "° " + dir, CX, 300, 3, 0xFFFFFFFF);

        BlockPos p = mc.player.blockPosition();
        Draw.centered(g, "X " + p.getX() + "   Y " + p.getY() + "   Z " + p.getZ(), CX, 336, 0xFFFFFFFF);
        String dim = mc.level == null ? "" : mc.level.dimension().identifier().getPath();
        Draw.centered(g, tr("uphone.compass.dim." + dim), CX, 352, 0xFF8A8A8E);
    }
}

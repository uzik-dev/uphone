package dev.vlads.uphone.apps;

import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.repository.PackRepository;

import java.util.ArrayList;
import java.util.List;

/** The resource packs of the game, switched on and off and ordered from the phone. Game thread only. */
final class PackControl {
    private PackControl() {
    }

    /** Every pack the game can see, that the player put there: the built-in ones are left out. */
    static List<String> files() {
        PackRepository repo = Minecraft.getInstance().getResourcePackRepository();
        List<String> ids = new ArrayList<>();
        for (String id : repo.getAvailableIds()) if (id.startsWith("file/")) ids.add(id);
        return ids;
    }

    /** The pack's name for a list: the file name without its folder and its ending. */
    static String name(String id) {
        String n = id.startsWith("file/") ? id.substring(5) : id;
        return n.toLowerCase().endsWith(".zip") ? n.substring(0, n.length() - 4) : n;
    }

    static boolean on(String id) {
        return Minecraft.getInstance().getResourcePackRepository().getSelectedIds().contains(id);
    }

    /** Looks at the folder again, so that a file just put there is found. */
    static void rescan() {
        Minecraft.getInstance().getResourcePackRepository().reload();
    }

    /** Switches a pack on at the top, or off; the game loads it at once. */
    static void set(String id, boolean on) {
        Minecraft mc = Minecraft.getInstance();
        PackRepository repo = mc.getResourcePackRepository();
        List<String> chosen = new ArrayList<>(repo.getSelectedIds());
        chosen.remove(id);
        if (on && repo.getAvailableIds().contains(id)) chosen.add(id);
        apply(repo, chosen);
    }

    /**
     * The packs of {@link #files()} as they weigh: the switched on ones first, the strongest at the top (a pack higher up
     * wins where two give the same texture), then the ones that are off.
     */
    static List<String> ordered() {
        List<String> chosen = new ArrayList<>();
        List<String> selected = new ArrayList<>(Minecraft.getInstance().getResourcePackRepository().getSelectedIds());
        for (int i = selected.size() - 1; i >= 0; i--) if (selected.get(i).startsWith("file/")) chosen.add(selected.get(i));
        for (String id : files()) if (!chosen.contains(id)) chosen.add(id);
        return chosen;
    }

    /** Whether another of the player's packs is switched on over (or under) this one, so that it can be moved that way. */
    static boolean canMove(String id, boolean up) {
        return neighbour(new ArrayList<>(Minecraft.getInstance().getResourcePackRepository().getSelectedIds()), id, up) >= 0;
    }

    /** One step up in strength, over the pack above it. */
    static void raise(String id) {
        move(id, true);
    }

    /** One step down in strength, under the pack below it. */
    static void lower(String id) {
        move(id, false);
    }

    /** Where the next of the player's packs lies in the chosen list, over or under this one; -1 for none. Built-in packs are skipped. */
    private static int neighbour(List<String> chosen, String id, boolean up) {
        int i = chosen.indexOf(id);
        if (i < 0) return -1;
        for (int j = i + (up ? 1 : -1); j >= 0 && j < chosen.size(); j += up ? 1 : -1) {
            if (chosen.get(j).startsWith("file/")) return j;
        }
        return -1;
    }

    private static void move(String id, boolean up) {
        PackRepository repo = Minecraft.getInstance().getResourcePackRepository();
        List<String> chosen = new ArrayList<>(repo.getSelectedIds());
        int i = chosen.indexOf(id), j = neighbour(chosen, id, up);
        if (i < 0 || j < 0) return;
        java.util.Collections.swap(chosen, i, j);
        apply(repo, chosen);
    }

    private static void apply(PackRepository repo, List<String> chosen) {
        Minecraft mc = Minecraft.getInstance();
        repo.setSelected(chosen);
        mc.options.updateResourcePacks(repo);
    }
}

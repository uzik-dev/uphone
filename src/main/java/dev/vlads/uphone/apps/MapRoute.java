package dev.vlads.uphone.apps;

import java.util.ArrayList;
import java.util.List;
import java.util.PriorityQueue;

/**
 * The way on foot over what the map has seen: along roads where it can, around water and houses, not up walls. Far
 * spots are looked for in steps of two blocks.
 */
final class MapRoute {
    private static final int FAR = 600, MARGIN = 40, MOST_LOOKED = 60_000;
    private static final int[][] MOVES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    private record Open(int at, float order) {
    }

    private MapRoute() {
    }

    /** Points {x, z} from the start to the goal, only where the way turns; null when none was found or it is too far. */
    static List<int[]> find(Terrain map, int fromX, int fromZ, int toX, int toZ) {
        int dist = Math.max(Math.abs(toX - fromX), Math.abs(toZ - fromZ));
        if (dist > FAR) return null;
        int step = dist > 150 ? 2 : 1;
        int x0 = Math.min(fromX, toX) - MARGIN, z0 = Math.min(fromZ, toZ) - MARGIN;
        int w = (Math.abs(toX - fromX) + 2 * MARGIN) / step + 1, h = (Math.abs(toZ - fromZ) + 2 * MARGIN) / step + 1;
        int start = (fromZ - z0) / step * w + (fromX - x0) / step, goal = (toZ - z0) / step * w + (toX - x0) / step;
        float[] cost = new float[w * h];
        int[] came = new int[w * h];
        Long[] columns = new Long[w * h];
        boolean[] read = new boolean[w * h], done = new boolean[w * h];
        java.util.Arrays.fill(cost, Float.MAX_VALUE);
        PriorityQueue<Open> open = new PriorityQueue<>((a, b) -> Float.compare(a.order, b.order));
        cost[start] = 0;
        came[start] = start;
        open.add(new Open(start, 0));
        for (int looked = 0; !open.isEmpty() && looked < MOST_LOOKED; ) {
            int at = open.poll().at;
            if (done[at]) continue;
            done[at] = true;
            looked++;
            if (at == goal) return path(came, start, goal, w, x0, z0, step, fromX, fromZ, toX, toZ);
            int i = at % w, j = at / w;
            Long here = column(map, columns, read, at, x0 + i * step, z0 + j * step);
            for (int[] move : MOVES) {
                int u = i + move[0], v = j + move[1];
                if (u < 0 || v < 0 || u >= w || v >= h) continue;
                int next = v * w + u;
                if (done[next]) continue;
                Long there = column(map, columns, read, next, x0 + u * step, z0 + v * step);
                float price = (move[0] != 0 && move[1] != 0 ? 1.414f : 1) * price(there);
                // More than a jump up, or a drop, between the two: a wall or a cliff.
                if (here != null && there != null && Math.abs(Terrain.height(there) - Terrain.height(here)) > step) price += 6;
                float total = cost[at] + price;
                if (total >= cost[next]) continue;
                cost[next] = total;
                came[next] = at;
                int dx = Math.abs(goal % w - u), dz = Math.abs(goal / w - v);
                open.add(new Open(next, total + (Math.max(dx, dz) + 0.414f * Math.min(dx, dz))));
            }
        }
        return null;
    }

    private static Long column(Terrain map, Long[] columns, boolean[] read, int at, int x, int z) {
        if (!read[at]) {
            read[at] = true;
            columns[at] = map.at(x, z);
        }
        return columns[at];
    }

    private static float price(Long column) {
        if (column == null) return 1.5f; // never seen
        return switch (Terrain.kind(column)) {
            case Terrain.ROAD -> 0.6f;
            case Terrain.TREE -> 2;
            case Terrain.WATER -> 3;
            case Terrain.BUILDING -> 8;
            case Terrain.LAVA -> 40;
            default -> 1;
        };
    }

    private static List<int[]> path(int[] came, int start, int goal, int w, int x0, int z0, int step, int fromX, int fromZ,
                                    int toX, int toZ) {
        List<int[]> out = new ArrayList<>();
        out.add(new int[]{toX, toZ});
        int lastDx = 2, lastDz = 2;
        for (int at = goal; at != start; at = came[at]) {
            int dx = came[at] % w - at % w, dz = came[at] / w - at / w;
            if (at != goal && (dx != lastDx || dz != lastDz)) out.add(new int[]{x0 + at % w * step, z0 + at / w * step});
            lastDx = dx;
            lastDz = dz;
        }
        out.add(new int[]{fromX, fromZ});
        return out.reversed();
    }
}

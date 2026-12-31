package rtxinstaller;

import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.stream.IntStream;

/**
 * The window's picture: a small island of blocks at night. Its light is ray traced once, texel by texel,
 * when the scene is made; after that a frame from any side only has to find which texel each pixel sees,
 * which is quick enough to keep it turning.
 */
final class Scene {
    /** The colour rays that leave the island return; the panel behind the picture uses the same one. */
    static final int BACK = 0x0D1017;

    private static final int N = 38;
    private static final int H = 34;
    private static final int GROUND = 14;
    private static final byte AIR = 0;
    private static final byte GRASS = 1;
    private static final byte DIRT = 2;
    private static final byte STONE = 3;
    private static final byte LOG = 4;
    private static final byte LEAVES = 5;
    private static final byte WATER = 6;
    private static final byte LAMP = 7;
    private static final byte PLANKS = 8;
    private static final byte ROOF = 9;
    private static final byte SAND = 10;
    private static final byte ORE = 11;
    /** Linear-light base colours, by block. */
    private static final double[][] COLOR = {
        {}, {.20, .42, .11}, {.27, .15, .08}, {.24, .25, .28}, {.20, .12, .06}, {.09, .26, .10}, {.02, .09, .13},
        {1, .55, .20}, {.50, .32, .15}, {.24, .09, .07}, {.55, .46, .28}, {.10, .55, .60}};
    /** Block centre and strength of every lamp. */
    private static final double[][] LAMPS = {{17.5, 16.5, 13.5, 60}, {26.5, 18.5, 22.5, 42}, {8.5, 17.5, 25.5, 30}};
    private static final double[] MOON = unit(-.35, .8, .5);

    private static final int TEXELS = 8;
    private static final double[] CENTER = {18.5, 14.5, 18.5};
    /** How many blocks fit across a frame. */
    private static final double SPAN = 38.5;

    private final byte[] blocks = new byte[N * N * H];
    /** For each block side ({@code cell * 6 + axis * 2 + (sign > 0 ? 1 : 0)}), where its light starts, or -1. */
    private final int[] sides = new int[N * N * H * 6];
    private final float[] baked;

    /** Where a ray stopped. */
    private static final class Hit {
        int cell;
        byte block;
        int axis;
        int sign;
        double distance;
    }

    Scene() {
        for (int x = 0; x < N; x++) {
            for (int z = 0; z < N; z++) {
                double dx = x - 18.5;
                double dz = z - 18.5;
                double angle = Math.atan2(dz, dx);
                double edge = 15 + 1.4 * Math.sin(3 * angle + 1) + 1.1 * Math.sin(7 * angle);
                double r = Math.sqrt(dx * dx + dz * dz) / edge;
                if (r >= 1) continue;
                int top = GROUND + (dx + dz < -11 ? 1 : 0) + (dx + dz < -17 ? 1 : 0);
                double px = x - 25.5;
                double pz = z - 27;
                double pond = Math.sqrt(px * px * .6 + pz * pz) + .7 * Math.sin(x * 1.3);
                int bottom = (int) (GROUND - 1.5 - 11 * Math.sqrt(1 - r * r) * (.75 + .25 * hash(x / 2, 3, z / 2)));
                for (int y = Math.max(1, bottom); y <= top; y++) {
                    byte block = y == top ? GRASS : y > top - 3 ? DIRT : hash(x, y, z) > .975 ? ORE : STONE;
                    if (pond < 5 && y >= GROUND - 1) block = y == GROUND ? AIR : WATER;
                    else if (pond < 6.2 && y == top) block = SAND;
                    set(x, y, z, block);
                }
            }
        }
        cabin(13, 9);
        tree(8, 19, 5);
        tree(27, 11, 6);
        tree(22, 5, 4);
        tree(17, 31, 4);
        for (int y = GROUND + 1; y < 18; y++) set(26, y, 22, LOG);
        for (int y = GROUND + 1; y < 17; y++) set(8, y, 25, LOG);
        for (double[] lamp : LAMPS) set((int) lamp[0], (int) lamp[1], (int) lamp[2], LAMP);
        baked = bake();
    }

    /** Works out the light of every texel that air touches. */
    private float[] bake() {
        Arrays.fill(sides, -1);
        int count = 0;
        for (int side = 0; side < sides.length; side++) {
            int cell = side / 6;
            if (blocks[cell] == AIR) continue;
            int[] at = {cell % N, cell / N / N, cell / N % N};
            at[side % 6 / 2] += side % 2 == 0 ? -1 : 1;
            if (get(at[0], at[1], at[2]) == AIR) sides[side] = count++;
        }
        float[] light = new float[count * TEXELS * TEXELS * 3];
        IntStream.range(0, sides.length).parallel().filter(side -> sides[side] >= 0).forEach(side -> {
            int cell = side / 6;
            int axis = side % 6 / 2;
            int sign = side % 2 == 0 ? -1 : 1;
            int[] at = {cell % N, cell / N / N, cell / N % N};
            double[] p = new double[3];
            for (int t = 0; t < TEXELS * TEXELS; t++) {
                p[axis] = at[axis] + (sign > 0 ? 1 : 0);
                p[(axis + 1) % 3] = at[(axis + 1) % 3] + (t % TEXELS + .5) / TEXELS;
                p[(axis + 2) % 3] = at[(axis + 2) % 3] + (t / TEXELS + .5) / TEXELS;
                double[] out = new double[3];
                shade(p, axis, sign, blocks[cell], out);
                for (int c = 0; c < 3; c++) light[(sides[side] * TEXELS * TEXELS + t) * 3 + c] = (float) out[c];
            }
        });
        return light;
    }

    private void cabin(int x0, int z0) {
        for (int x = 0; x < 9; x++) {
            for (int z = 0; z < 8; z++) {
                boolean wall = x == 0 || z == 0 || x == 8 || z == 7;
                boolean corner = (x == 0 || x == 8) && (z == 0 || z == 7);
                set(x0 + x, GROUND, z0 + z, PLANKS);
                for (int y = 1; y <= 4; y++) {
                    boolean door = z == 7 && x == 2 && y < 4;
                    boolean window = y >= 2 && y < 4 && (z == 7 && (x == 5 || x == 6) || x == 8 && z > 1 && z < 6 && z != 4);
                    set(x0 + x, GROUND + y, z0 + z, corner ? LOG : wall && !door && !window ? PLANKS : AIR);
                }
            }
        }
        for (int step = 0; step < 5; step++) {
            for (int x = -1; x < 10; x++) {
                set(x0 + x, GROUND + 5 + step, z0 - 1 + step, ROOF);
                set(x0 + x, GROUND + 5 + step, z0 + 8 - step, ROOF);
                for (int z = step; z < 8 - step; z++) if (x == 0 || x == 8) set(x0 + x, GROUND + 5 + step, z0 + z, PLANKS);
            }
        }
    }

    private void tree(int x, int z, int height) {
        int base = GROUND;
        while (get(x, base + 1, z) != AIR) base++;
        for (int dy = height - 2; dy <= height + 1; dy++) {
            int size = dy > height - 1 ? 1 : 2;
            for (int dx = -size; dx <= size; dx++) {
                for (int dz = -size; dz <= size; dz++) {
                    if (Math.abs(dx) == size && Math.abs(dz) == size && hash(x + dx, dy, z + dz) > .35) continue;
                    set(x + dx, base + dy, z + dz, LEAVES);
                }
            }
        }
        for (int y = 1; y < height; y++) set(x, base + y, z, LOG);
    }

    private void set(int x, int y, int z, byte block) {
        if (x >= 0 && y >= 0 && z >= 0 && x < N && y < H && z < N) blocks[(y * N + z) * N + x] = block;
    }

    private byte get(int x, int y, int z) {
        return x < 0 || y < 0 || z < 0 || x >= N || y >= H || z >= N ? AIR : blocks[(y * N + z) * N + x];
    }

    private static double[] unit(double x, double y, double z) {
        double length = Math.sqrt(x * x + y * y + z * z);
        return new double[] {x / length, y / length, z / length};
    }

    /** A repeatable value in 0..1 for a grid cell. */
    private static double hash(int x, int y, int z) {
        int h = x * 374761393 + y * 668265263 + z * 1274126177;
        h = (h ^ h >>> 13) * 1103515245;
        return ((h ^ h >>> 16) & 0xFFFF) / 65535.0;
    }

    /** Walks the grid cell by cell. False when the ray reaches {@code limit} or leaves without a hit. */
    private boolean trace(double[] o, double[] d, double limit, Hit hit) {
        int[] cell = new int[3];
        int[] step = new int[3];
        double[] next = new double[3];
        double[] delta = new double[3];
        for (int i = 0; i < 3; i++) {
            cell[i] = (int) Math.floor(o[i]);
            step[i] = d[i] < 0 ? -1 : 1;
            delta[i] = Math.abs(d[i]) < 1e-9 ? 1e9 : Math.abs(1 / d[i]);
            next[i] = delta[i] * (d[i] < 0 ? o[i] - cell[i] : cell[i] + 1 - o[i]);
        }
        while (true) {
            int axis = next[0] < next[1] ? next[0] < next[2] ? 0 : 2 : next[1] < next[2] ? 1 : 2;
            double t = next[axis];
            if (t > limit) return false;
            cell[axis] += step[axis];
            next[axis] += delta[axis];
            int size = axis == 1 ? H : N;
            if (step[axis] < 0 ? cell[axis] < 0 : cell[axis] >= size) return false;
            byte block = get(cell[0], cell[1], cell[2]);
            if (block != AIR) {
                hit.block = block;
                hit.cell = (cell[1] * N + cell[2]) * N + cell[0];
                hit.axis = axis;
                hit.sign = -step[axis];
                hit.distance = t;
                return true;
            }
        }
    }

    /** The light leaving one texel of a block's side. */
    private void shade(double[] p, int axis, int sign, byte block, double[] out) {
        int[] texel = new int[3];
        for (int i = 0; i < 3; i++) texel[i] = (int) Math.floor(p[i] * TEXELS + (i == axis ? sign * .5 : 0));
        p[axis] += sign * 1e-4;
        double grain = hash(texel[0], texel[1], texel[2]);
        double[] base = COLOR[block];
        if (block == LAMP) {
            double glow = 1.0 + .9 * grain;
            for (int i = 0; i < 3; i++) out[i] += base[i] * glow;
            return;
        }
        if (block == GRASS && axis != 1 && Math.floorMod(texel[1], 8) < 6 - (grain > .5 ? 1 : 0)) base = COLOR[DIRT];
        double tone = .72 + .5 * grain;
        if ((block == PLANKS || block == ROOF) && Math.floorMod(axis == 1 ? texel[2] : texel[1], 4) == 0) tone *= .62;
        if (block == LOG && axis != 1) tone *= Math.floorMod(texel[0] + texel[2], 3) == 0 ? .6 : 1.1;

        double[] light = new double[3];
        Hit other = new Hit();
        double facing = MOON[axis] * sign;
        if (facing > 0 && !trace(p, MOON, 99, other)) {
            light[0] += .045 * facing;
            light[1] += .085 * facing;
            light[2] += .20 * facing;
        }
        for (int i = 0; i < 6; i++) {
            double a = (i + hash(texel[0], i, texel[2])) * Math.PI / 3;
            double up = .25 + .7 * hash(texel[2], texel[1], i);
            double around = Math.sqrt(1 - up * up);
            double[] ray = {0, 0, 0};
            ray[axis] = sign * up;
            ray[(axis + 1) % 3] = around * Math.cos(a);
            ray[(axis + 2) % 3] = around * Math.sin(a);
            if (!trace(p, ray, 12, other)) {
                light[0] += .008;
                light[1] += .013;
                light[2] += .028;
            } else if (other.block == LAMP) {
                light[0] += .12;
                light[1] += .07;
                light[2] += .03;
            }
        }
        for (double[] lamp : LAMPS) {
            double wash = 0;
            for (int i = 0; i < 4; i++) {
                double[] to = new double[3];
                double square = 0;
                for (int k = 0; k < 3; k++) {
                    to[k] = lamp[k] + .9 * (hash(texel[k] + 31 * k, i, texel[(k + 1) % 3]) - .5) - p[k];
                    square += to[k] * to[k];
                }
                double distance = Math.sqrt(square);
                for (int k = 0; k < 3; k++) to[k] /= distance;
                double cosine = to[axis] * sign;
                if (cosine > 0 && (!trace(p, to, distance, other) || other.block == LAMP)) {
                    wash += lamp[3] * cosine / (4 * (1.5 + square));
                }
            }
            light[0] += wash;
            light[1] += wash * .56;
            light[2] += wash * .22;
        }
        for (int i = 0; i < 3; i++) out[i] += base[i] * tone * light[i] * 2.1;
    }

    /** Adds what a ray sees at {@code hit}; water also shows what it mirrors, with moving ripples. */
    private void look(double[] o, double[] d, Hit hit, double time, boolean mirrored, double[] out) {
        double[] p = new double[3];
        for (int i = 0; i < 3; i++) p[i] = o[i] + d[i] * hit.distance;
        int u = texel(p[(hit.axis + 1) % 3]);
        int v = texel(p[(hit.axis + 2) % 3]);
        int side = sides[hit.cell * 6 + hit.axis * 2 + (hit.sign > 0 ? 1 : 0)];
        if (side < 0) return;
        int at = ((side * TEXELS + v) * TEXELS + u) * 3;
        for (int i = 0; i < 3; i++) out[i] += baked[at + i];
        if (hit.block != WATER || hit.axis != 1 || mirrored) return;
        double x = Math.floor(p[0] * TEXELS) / TEXELS;
        double z = Math.floor(p[2] * TEXELS) / TEXELS;
        double[] mirror = unit(d[0] + .035 * Math.sin(5 * z + 2.1 * time + x), -d[1], d[2] + .035 * Math.sin(4 * x - 1.7 * time));
        p[1] += 1e-4;
        double[] seen = {.02, .035, .07};
        if (trace(p, mirror, 99, hit)) {
            Arrays.fill(seen, 0);
            look(p, mirror, hit, time, true, seen);
        }
        for (int i = 0; i < 3; i++) out[i] += seen[i] * .6;
    }

    private static int texel(double p) {
        return Math.min(TEXELS - 1, (int) ((p - Math.floor(p)) * TEXELS));
    }

    /**
     * Draws a square frame into {@code image}. Angles are in radians, {@code lift} in blocks; {@code grid}
     * squared is how many rays each pixel gets.
     */
    void draw(BufferedImage image, double yaw, double pitch, double lift, double time, int grid) {
        int size = image.getWidth();
        double[] forward = {-Math.cos(pitch) * Math.sin(yaw), -Math.sin(pitch), -Math.cos(pitch) * Math.cos(yaw)};
        double[] right = {Math.cos(yaw), 0, -Math.sin(yaw)};
        double[] up = {right[1] * forward[2] - right[2] * forward[1], right[2] * forward[0] - right[0] * forward[2],
            right[0] * forward[1] - right[1] * forward[0]};
        double scale = SPAN / size;
        float[] pixels = new float[size * size * 4];
        IntStream.range(0, size).parallel().forEach(py -> {
            Hit hit = new Hit();
            double[] origin = new double[3];
            double[] sum = new double[3];
            for (int px = 0; px < size; px++) {
                Arrays.fill(sum, 0);
                int hits = 0;
                for (int sample = 0; sample < grid * grid; sample++) {
                    double u = (px + (sample % grid + .5) / grid - size / 2.0) * scale;
                    double v = (size / 2.0 - py - (sample / grid + .5) / grid) * scale - lift;
                    double enter = 0;
                    double leave = 1e9;
                    for (int i = 0; i < 3; i++) {
                        origin[i] = CENTER[i] + right[i] * u + up[i] * v - forward[i] * 60;
                        double a = -origin[i] / forward[i];
                        double b = ((i == 1 ? H : N) - origin[i]) / forward[i];
                        enter = Math.max(enter, Math.min(a, b));
                        leave = Math.min(leave, Math.max(a, b));
                    }
                    if (!(enter < leave)) continue;
                    for (int i = 0; i < 3; i++) origin[i] += forward[i] * (enter - 1e-6);
                    if (!trace(origin, forward, 1e9, hit)) continue;
                    hits++;
                    look(origin, forward, hit, time, false, sum);
                }
                int at = (py * size + px) * 4;
                for (int i = 0; i < 3; i++) pixels[at + i] = (float) (sum[i] / (grid * grid));
                pixels[at + 3] = hits / (float) (grid * grid);
            }
        });
        develop(image, pixels, size);
    }

    /** Adds the glow around bright parts, worked out at a quarter of the size, and turns light into colour. */
    private static void develop(BufferedImage image, float[] pixels, int size) {
        int small = (size + 3) / 4;
        float[] glow = new float[small * small * 3];
        for (int i = 0; i < size * size; i++) {
            int at = (i / size / 4 * small + i % size / 4) * 3;
            for (int c = 0; c < 3; c++) glow[at + c] += Math.max(0, pixels[i * 4 + c] - .55f) / 16;
        }
        int radius = Math.max(1, small / 34);
        for (int pass = 0; pass < 3; pass++) {
            glow = blur(glow, small, small, radius, 3, small * 3);
            glow = blur(glow, small, small, radius, small * 3, 3);
        }
        float[] spill = glow;
        int[] rgb = new int[size * size];
        IntStream.range(0, size).parallel().forEach(y -> {
            double gy = Math.max(0, Math.min(small - 1.001, (y + .5) / 4 - .5));
            for (int x = 0; x < size; x++) {
                double gx = Math.max(0, Math.min(small - 1.001, (x + .5) / 4 - .5));
                int corner = ((int) gy * small + (int) gx) * 3;
                double fx = gx - (int) gx;
                double fy = gy - (int) gy;
                int at = (y * size + x) * 4;
                int colour = 0;
                for (int c = 0; c < 3; c++) {
                    double around = (spill[corner + c] * (1 - fx) + spill[corner + 3 + c] * fx) * (1 - fy)
                            + (spill[corner + small * 3 + c] * (1 - fx) + spill[corner + small * 3 + 3 + c] * fx) * fy;
                    double back = BACK_LIGHT[c] * (1 - pixels[at + 3]);
                    double dark = Math.exp(-(pixels[at + c] + around * .55) * 1.5);
                    colour = colour << 8 | GAMMA[(int) ((1 - (1 - back) * dark) * (GAMMA.length - 1))];
                }
                rgb[y * size + x] = colour;
            }
        });
        image.setRGB(0, 0, size, size, rgb, 0, size);
    }

    private static final int[] GAMMA = IntStream.range(0, 4096)
            .map(i -> (int) Math.round(255 * Math.pow(i / 4095.0, 1 / 2.2))).toArray();
    private static final double[] BACK_LIGHT = IntStream.of(16, 8, 0)
            .mapToDouble(shift -> Math.pow((BACK >> shift & 255) / 255.0, 2.2)).toArray();

    /** One box blur along {@code step}, for each of {@code lines} lines of RGB values. */
    private static float[] blur(float[] in, int length, int lines, int radius, int step, int lineStep) {
        float[] out = new float[in.length];
        IntStream.range(0, lines).parallel().forEach(line -> {
            for (int c = 0; c < 3; c++) {
                int start = line * lineStep + c;
                double sum = 0;
                for (int i = 0; i < Math.min(radius, length); i++) sum += in[start + i * step];
                for (int i = 0; i < length; i++) {
                    if (i + radius < length) sum += in[start + (i + radius) * step];
                    if (i - radius - 1 >= 0) sum -= in[start + (i - radius - 1) * step];
                    out[start + i * step] = (float) (sum / (2 * radius + 1));
                }
            }
        });
        return out;
    }
}

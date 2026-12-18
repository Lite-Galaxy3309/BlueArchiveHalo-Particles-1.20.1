package com.minecraftwork.bluearchivehalo;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/** Compiles reference halos into bounded particle geometry: outline strokes plus fill dots. */
public final class ParticleHaloRenderer {
    private static final int MAX_DOTS = 224;
    private static final int DECORATION_DOTS = 96;
    private static final int MAX_SEGMENTS = 220;
    private static final int VIEWER_BUDGET = 448;
    private static final float DUST_SIZE = 0.38F;
    private static final Matrix HEAD_TILT = Matrix.rotation(0, -18, 0);
    private final BlueArchiveHaloPlugin plugin;
    private final Compiler compiler;
    private final Map<String, Definition> definitions = new ConcurrentHashMap<>();
    private final Set<String> requested = ConcurrentHashMap.newKeySet();
    private int frame;

    public ParticleHaloRenderer(BlueArchiveHaloPlugin plugin) {
        this.plugin = plugin;
        this.compiler = new Compiler(getClass().getClassLoader(), plugin.getLogger());
    }

    public void tick() {
        var players = new ArrayList<>(plugin.getServer().getOnlinePlayers());
        if (players.isEmpty()) return;
        var remaining = new HashMap<Player, Integer>();
        var locations = new HashMap<Player, Location>();
        for (Player player : players) locations.put(player, player.getLocation());
        int start = Math.floorMod(frame++, players.size());
        for (int i = 0; i < players.size(); i++) {
            Player owner = players.get((i + start) % players.size());
            HaloPreset preset = HaloPreset.get(plugin.preset(owner.getUniqueId()));
            if (preset == null) continue;
            if (requested.add(preset.definition)) {
                String id = preset.definition;
                plugin.getServer().getScheduler().runTaskAsynchronously(plugin, () -> {
                    try {
                        definitions.put(id, compiler.compile(id));
                    } catch (RuntimeException | IOException exception) {
                        plugin.getLogger().warning("Cannot compile halo " + id + ": " + exception.getMessage());
                    }
                });
            }
            Definition definition = definitions.get(preset.definition);
            if (definition == null) continue;
            Location feet = locations.get(owner);
            double yaw = Math.toRadians(feet.getYaw());
            double cos = Math.cos(yaw), sin = Math.sin(yaw);
            Vec offset = definition.offset.yaw(cos, sin);
            double x = feet.getX() + offset.x;
            double y = feet.getY() + owner.getEyeHeight() + 0.22 + offset.y;
            double z = feet.getZ() + offset.z;
            boolean publicHalo = plugin.isPublic(owner.getUniqueId());
            boolean lines = plugin.isCombinedMode(owner.getUniqueId());
            boolean drawAllDots = !lines || definition.renderMode == RenderMode.DOTS;
            boolean drawDecorations = lines && definition.renderMode == RenderMode.HYBRID;
            boolean drawStrokes = lines && definition.renderMode != RenderMode.DOTS;
            Dot[] dots = definition.dots;
            Segment[] segments = definition.segments;
            double[] xs = new double[dots.length], zs = new double[dots.length];
            for (int p = 0; p < dots.length; p++) {
                Vec v = dots[p].position;
                xs[p] = x + v.x * cos - v.z * sin;
                zs[p] = z + v.x * sin + v.z * cos;
            }
            for (Player viewer : players) {
                if (viewer != owner && (!publicHalo || !viewer.canSee(owner))) continue;
                Location view = locations.get(viewer);
                if (view.getWorld() != feet.getWorld()) continue;
                double dx = view.getX() - x, dy = view.getY() - y, dz = view.getZ() - z;
                double distance = dx * dx + dy * dy + dz * dz;
                if (distance > 32 * 32) continue;
                int stride = distance > 20 * 20 ? 3 : distance > 12 * 12 ? 2 : 1;
                int spare = remaining.getOrDefault(viewer, VIEWER_BUDGET);
                if (drawAllDots || drawDecorations) {
                    int limit = drawStrokes ? Math.max(32, spare * 2 / 3) : spare;
                    int first = Math.floorMod(frame, stride);
                    int used = 0;
                    for (int p = first; p < dots.length && used < limit; p += stride, used++) {
                        Dot dot = dots[p];
                        if (drawDecorations && dot.ring) continue;
                        viewer.spawnParticle(Particle.REDSTONE, xs[p], y + dot.position.y, zs[p], 1, 0, 0, 0, 0, dot.dust);
                    }
                    spare -= used;
                }
                if (drawStrokes) {
                    int first = Math.floorMod(frame, stride);
                    for (int s = first; s < segments.length && spare > 0; s += stride) {
                        Segment segment = segments[s];
                        double ax = x + segment.a.x * cos - segment.a.z * sin;
                        double az = z + segment.a.x * sin + segment.a.z * cos;
                        double bx = x + segment.b.x * cos - segment.b.z * sin;
                        double bz = z + segment.b.x * sin + segment.b.z * cos;
                        double sx = bx - ax, sy = segment.b.y - segment.a.y, sz = bz - az;
                        int steps = Math.max(1, Math.min(4, (int) Math.ceil(Math.sqrt(sx * sx + sy * sy + sz * sz) / 0.04D)));
                        for (int step = 0; step < steps && spare > 0; step++, spare--) {
                            double t = (step + 0.5D) / steps;
                            viewer.spawnParticle(Particle.REDSTONE, ax + sx * t, y + segment.a.y + sy * t, az + sz * t,
                                    1, 0, 0, 0, 0, segment.dust);
                        }
                    }
                }
                remaining.put(viewer, spare);
            }
        }
    }

    static final class Compiler {
        private final ClassLoader resources;
        private final Logger log;
        private final Map<String, Raster> rasters = new HashMap<>();
        private final Map<Integer, Particle.DustOptions> dust = new HashMap<>();

        Compiler(ClassLoader resources, Logger log) {
            this.resources = resources;
            this.log = log;
        }

        synchronized Definition compile(String id) throws IOException {
            String path = resourcePath(id);
            int slash = path.lastIndexOf('/');
            path = path.substring(0, slash) + "/halo_definitions/" + path.substring(slash + 1) + ".json";
            JsonObject root;
            try (var reader = new InputStreamReader(open(path), StandardCharsets.UTF_8)) {
                root = JsonParser.parseReader(reader).getAsJsonObject();
            }
            JsonObject positioning = root.getAsJsonObject("positioning");
            Vec offset = vector(positioning, "offset");
            double sourceScale = number(positioning, "scale", 1);
            List<Surface> surfaces = new ArrayList<>();
            collect(root.getAsJsonArray("layers"), new Transform(Vec.ZERO, Matrix.IDENTITY, sourceScale), surfaces);
            if (surfaces.isEmpty()) throw new IOException("no supported geometry in " + id);
            double radius = 0;
            for (Surface surface : surfaces) for (Dot dot : surface.dots) {
                radius = Math.max(radius, Math.hypot(dot.position.x, dot.position.z));
            }
            double scale = radius > 0 ? Math.min(1.65, 0.83 / radius) : 1;
            boolean anyBody = false;
            var bodyDots = new ArrayList<RawDot>();
            var decorationDots = new ArrayList<RawDot>();
            var rawSegments = new ArrayList<RawSegment>();
            double maxRadius = 0;
            for (Surface surface : surfaces) maxRadius = Math.max(maxRadius, surface.radius);
            for (Surface surface : surfaces) {
                // The main body is the ring itself or the largest surface; the rest are attachments.
                boolean bodySurface = (surface.ring || surface.radius >= 0.7 * maxRadius) && surface.segments.size() >= 8;
                if (bodySurface) {
                    anyBody = true;
                    rawSegments.addAll(surface.segments);
                }
                for (Dot dot : surface.dots) {
                    RawDot raw = new RawDot(dot.position, dot.dust.getColor().asRGB(), bodySurface && dot.ring);
                    if (raw.ring) bodyDots.add(raw); else decorationDots.add(raw);
                }
            }
            var used = new HashSet<Cell>();
            var merged = new ArrayList<RawDot>();
            merged.addAll(merge(decorationDots, scale, DECORATION_DOTS, used));
            int decorations = merged.size();
            merged.addAll(merge(bodyDots, scale, MAX_DOTS - merged.size(), used));
            RenderMode mode = anyBody ? (decorations > 0 ? RenderMode.HYBRID : RenderMode.LINES) : RenderMode.DOTS;

            int segmentStride = Math.max(1, (rawSegments.size() + MAX_SEGMENTS - 1) / MAX_SEGMENTS);
            var segments = new ArrayList<Segment>(Math.min(rawSegments.size(), MAX_SEGMENTS));
            for (int i = 0; i < rawSegments.size() && segments.size() < MAX_SEGMENTS; i += segmentStride) {
                RawSegment raw = rawSegments.get(i);
                segments.add(new Segment(HEAD_TILT.apply(raw.a.scale(scale)), HEAD_TILT.apply(raw.b.scale(scale)),
                        dust(raw.rgb)));
            }
            Dot[] finalDots = new Dot[merged.size()];
            for (int i = 0; i < finalDots.length; i++) {
                RawDot raw = merged.get(i);
                finalDots[i] = new Dot(HEAD_TILT.apply(raw.position.scale(scale)), dust(raw.rgb), raw.ring);
            }
            log.info("Compiled " + id + " surfaces=" + surfaces.size() + " dots=" + finalDots.length
                    + " strokes=" + segments.size() + " mode=" + mode);
            return new Definition(offset, finalDots, segments.toArray(new Segment[0]), mode);
        }

        private Particle.DustOptions dust(int rgb) {
            return dust.computeIfAbsent(rgb, value -> new Particle.DustOptions(Color.fromRGB(value), DUST_SIZE));
        }

        private void collect(JsonArray nodes, Transform parent, List<Surface> surfaces) throws IOException {
            if (nodes == null) return;
            for (JsonElement element : nodes) {
                JsonObject node = element.getAsJsonObject();
                Vec r = vector(node, "rotation");
                Transform transform = new Transform(parent.apply(vector(node, "position")),
                        parent.rotation.multiply(Matrix.rotation(r.x, r.y, r.z)),
                        parent.scale * number(node, "scale", 1));
                double tilt = Math.max(Math.abs(r.x), Math.abs(r.y));
                JsonArray primitives = node.getAsJsonArray("primitives");
                if (primitives != null && !primitives.isEmpty()) {
                    for (JsonElement primitive : primitives) surface(primitive.getAsJsonObject(), transform, tilt, surfaces);
                } else if (node.has("primitive")) {
                    surface(node.getAsJsonObject("primitive"), transform, tilt, surfaces);
                }
                collect(node.getAsJsonArray("children"), transform, surfaces);
            }
        }

        private void surface(JsonObject primitive, Transform transform, double tilt, List<Surface> surfaces) throws IOException {
            String type = primitive.get("type").getAsString();
            boolean ring = type.equals("ring");
            if (!ring && !type.equals("billboard")) throw new IOException("unsupported primitive " + type);
            JsonArray size = primitive.getAsJsonArray("size");
            double a = size.get(0).getAsDouble(), b = size.get(1).getAsDouble();
            String outer = primitive.get(primitive.has("outer_texture") ? "outer_texture" : "texture").getAsString();
            String inner = ring && primitive.has("inner_texture") ? primitive.get("inner_texture").getAsString() : outer;
            int segments = ring ? (int) Math.max(3, number(primitive, "segments", 32)) : 0;
            surfaces.add(build(outer, transform, tilt, a, b, segments, false));
            if (!outer.equals(inner)) surfaces.add(build(inner, transform, tilt, a, b, segments, true));
        }

        private Surface build(String texture, Transform transform, double tilt, double a, double b,
                              int segments, boolean inner) throws IOException {
            Raster raster = raster(texture);
            var dots = new ArrayList<Dot>(raster.pixels.length);
            var segmentsOut = new ArrayList<RawSegment>();
            var cells = new HashSet<Integer>(raster.pixels.length * 2);
            for (Pixel pixel : raster.pixels) cells.add(pixel.iy * raster.cols + pixel.ix);
            boolean ring = segments > 0 || isRing(raster, cells);
            Set<Integer> body = segments > 0 ? cells : (ring ? bodyCells(raster, cells) : cells);
            double surfaceRadius = 0;
            for (Pixel pixel : raster.pixels) {
                int cell = pixel.iy * raster.cols + pixel.ix;
                boolean onBody = body.contains(cell);
                Vec localPoint = transform.apply(local(pixel.u, pixel.v, a, b, segments, inner));
                dots.add(new Dot(localPoint, dust(pixel.rgb), onBody));
                surfaceRadius = Math.max(surfaceRadius, Math.hypot(localPoint.x, localPoint.z));
                if (!onBody) continue;
                double u0 = (double) pixel.ix / raster.cols, u1 = (double) (pixel.ix + 1) / raster.cols;
                double v0 = (double) pixel.iy / raster.rows, v1 = (double) (pixel.iy + 1) / raster.rows;
                if (pixel.ix == 0 || !body.contains(pixel.iy * raster.cols + pixel.ix - 1)) {
                    edge(segmentsOut, transform, pixel.rgb, u0, v0, u0, v1, a, b, segments, inner);
                }
                if (pixel.ix == raster.cols - 1 || !body.contains(pixel.iy * raster.cols + pixel.ix + 1)) {
                    edge(segmentsOut, transform, pixel.rgb, u1, v0, u1, v1, a, b, segments, inner);
                }
                if (pixel.iy == 0 || !body.contains((pixel.iy - 1) * raster.cols + pixel.ix)) {
                    edge(segmentsOut, transform, pixel.rgb, u0, v0, u1, v0, a, b, segments, inner);
                }
                if (pixel.iy == raster.rows - 1 || !body.contains((pixel.iy + 1) * raster.cols + pixel.ix)) {
                    edge(segmentsOut, transform, pixel.rgb, u0, v1, u1, v1, a, b, segments, inner);
                }
            }
            ensureRingStroke(segmentsOut, transform, raster, body, a, b, segments, ring);
            return new Surface(dots, segmentsOut, ring, surfaceRadius);
        }

        /**
         * Splits a hollow mask into its main radial band and anything protruding beyond it.
         * Body cells become strokes; protruding cells stay as 3D particles.
         */
        private static Set<Integer> bodyCells(Raster raster, Set<Integer> cells) {
            int n = cells.size();
            if (n == 0) return cells;
            double cx = 0, cy = 0;
            for (int cell : cells) {
                cx += (double) (cell % raster.cols);
                cy += (double) (cell / raster.cols);
            }
            cx /= n;
            cy /= n;
            int bins = 48;
            double[] low = new double[bins], high = new double[bins];
            java.util.Arrays.fill(low, Double.MAX_VALUE);
            java.util.Arrays.fill(high, -1);
            for (int cell : cells) {
                double dx = cell % raster.cols - cx, dy = cell / raster.cols - cy;
                double radius = Math.hypot(dx, dy);
                int bin = (int) Math.floor((Math.atan2(dy, dx) + Math.PI) / (2 * Math.PI) * bins);
                bin = Math.min(bins - 1, Math.max(0, bin));
                low[bin] = Math.min(low[bin], radius);
                high[bin] = Math.max(high[bin], radius);
            }
            double inner = median(low), outer = median(high);
            if (outer <= 0) return cells;
            double tolerance = Math.max(1.8, 0.12 * (outer - inner) + 1.0);
            var body = new HashSet<Integer>(n * 2);
            for (int cell : cells) {
                double dx = cell % raster.cols - cx, dy = cell / raster.cols - cy;
                double radius = Math.hypot(dx, dy);
                if (radius >= inner - tolerance && radius <= outer + tolerance) body.add(cell);
            }
            return body;
        }

        private static double median(double[] values) {
            var list = new ArrayList<Double>(values.length);
            for (double value : values) if (value != Double.MAX_VALUE && value >= 0) list.add(value);
            if (list.isEmpty()) return 0;
            java.util.Collections.sort(list);
            return list.get(list.size() / 2);
        }

        /** Thin annuli can yield too few contour edges; fall back to a stable circular stroke. */
        private void ensureRingStroke(List<RawSegment> out, Transform transform, Raster raster, Set<Integer> cells,
                                      double a, double b, int segments, boolean ring) {
            if (!ring || out.size() >= 24) return;
            int count = 32;
            int rgb = averageColor(raster);
            if (segments > 0) {
                circle(out, transform, rgb, a, b * 0.5, count);
                circle(out, transform, rgb, a, -b * 0.5, count);
                return;
            }
            double cx = 0, cy = 0;
            for (int cell : cells) {
                cx += cell % raster.cols;
                cy += cell / raster.cols;
            }
            cx /= cells.size();
            cy /= cells.size();
            double mean = 0;
            for (int cell : cells) mean += Math.hypot(cell % raster.cols - cx, cell / raster.cols - cy);
            mean /= cells.size();
            double radius = mean * a / Math.max(1, raster.cols);
            circle(out, transform, rgb, radius, 0, count);
        }

        private void circle(List<RawSegment> out, Transform transform, int rgb, double radius, double y, int count) {
            Vec previous = null, first = null;
            for (int i = 0; i <= count; i++) {
                double angle = 2 * Math.PI * i / count;
                Vec point = transform.apply(new Vec(Math.cos(angle) * radius, y, Math.sin(angle) * radius));
                if (previous == null) {
                    first = point;
                } else {
                    out.add(new RawSegment(previous, point, rgb));
                }
                previous = point;
            }
        }

        private static int averageColor(Raster raster) {
            long r = 0, g = 0, b = 0;
            for (Pixel pixel : raster.pixels) {
                r += (pixel.rgb >>> 16) & 0xff;
                g += (pixel.rgb >>> 8) & 0xff;
                b += pixel.rgb & 0xff;
            }
            int n = Math.max(1, raster.pixels.length);
            return ((int) (r / n) << 16) | ((int) (g / n) << 8) | (int) (b / n);
        }

        /** A ring-shaped mask is hollow near its centroid; a solid decoration is not. */
        private static boolean isRing(Raster raster, Set<Integer> cells) {
            int n = cells.size();
            if (n < 8) return false;
            double cx = 0, cy = 0;
            for (int cell : cells) {
                cx += cell % raster.cols;
                cy += cell / raster.cols;
            }
            cx /= n;
            cy /= n;
            double maxRadius = 0;
            for (int cell : cells) {
                maxRadius = Math.max(maxRadius, Math.hypot(cell % raster.cols - cx, cell / raster.cols - cy));
            }
            if (maxRadius < 2) return false;
            int inside = 0, empty = 0;
            int x0 = Math.max(0, (int) Math.floor(cx - 0.4 * maxRadius));
            int x1 = Math.min(raster.cols - 1, (int) Math.ceil(cx + 0.4 * maxRadius));
            int y0 = Math.max(0, (int) Math.floor(cy - 0.4 * maxRadius));
            int y1 = Math.min(raster.rows - 1, (int) Math.ceil(cy + 0.4 * maxRadius));
            for (int y = y0; y <= y1; y++) {
                for (int x = x0; x <= x1; x++) {
                    if (Math.hypot(x - cx, y - cy) > 0.4 * maxRadius) continue;
                    inside++;
                    if (!cells.contains(y * raster.cols + x)) empty++;
                }
            }
            return inside > 0 && (double) empty / inside >= 0.55;
        }

        private void edge(List<RawSegment> out, Transform transform, int rgb, double ua, double va,
                          double ub, double vb, double a, double b, int segments, boolean inner) {
            out.add(new RawSegment(transform.apply(local(ua, va, a, b, segments, inner)),
                    transform.apply(local(ub, vb, a, b, segments, inner)), rgb));
        }

        private Vec local(double u, double v, double a, double b, int segments, boolean inner) {
            if (segments > 0) {
                double index = u * segments;
                double angle = Math.floor(index) * 2 * Math.PI / segments;
                double next = angle + 2 * Math.PI / segments;
                double t = index - Math.floor(index);
                double radius = inner ? a * 0.985 : a;
                return new Vec(radius * blend(Math.cos(angle), Math.cos(next), t), (0.5 - v) * b,
                        radius * blend(Math.sin(angle), Math.sin(next), t));
            }
            return new Vec((u - 0.5) * a, 0, (0.5 - v) * b);
        }

        private Raster raster(String reference) throws IOException {
            Raster cached = rasters.get(reference);
            if (cached != null) return cached;
            String path = resourcePath(reference);
            BufferedImage image;
            try (InputStream stream = open(path)) {
                image = ImageIO.read(stream);
            }
            if (image == null) throw new IOException("invalid PNG " + path);
            int w = image.getWidth(), h = image.getHeight();
            int cols = Math.min(w, Math.max(1, (int) Math.round(Math.sqrt(900.0 * w / h))));
            int rows = Math.min(h, Math.max(1, 900 / cols));
            int[] row = new int[w];
            int[] best = new int[cols * rows];
            long[] score = new long[best.length];
            int[] px = new int[best.length], py = new int[best.length];
            for (int y = 0; y < h; y++) {
                image.getRGB(0, y, w, 1, row, 0, w);
                int iy = y * rows / h;
                for (int x = 0; x < w; x++) {
                    int argb = row[x], alpha = argb >>> 24;
                    if (alpha < 48) continue;
                    int ix = x * cols / w, cell = iy * cols + ix;
                    long dx = (2L * x + 1) * cols - (2L * ix + 1) * w;
                    long dy = (2L * y + 1) * rows - (2L * iy + 1) * h;
                    long rank = (long) alpha * 1_000_000_000L - dx * dx - dy * dy;
                    if (rank <= score[cell]) continue;
                    score[cell] = rank;
                    best[cell] = argb;
                    px[cell] = x;
                    py[cell] = y;
                }
            }
            var pixels = new ArrayList<Pixel>();
            for (int i = 0; i < best.length; i++) {
                if (score[i] == 0) continue;
                pixels.add(new Pixel(i % cols, i / cols, (px[i] + 0.5) / w, (py[i] + 0.5) / h, best[i] & 0xffffff));
            }
            if (pixels.isEmpty()) throw new IOException("no visible pixels in " + path);
            Raster raster = new Raster(cols, rows, pixels.toArray(new Pixel[0]));
            rasters.put(reference, raster);
            return raster;
        }

        private InputStream open(String path) throws IOException {
            InputStream stream = resources.getResourceAsStream(path);
            if (stream == null) throw new IOException("missing resource " + path);
            return stream;
        }
    }

    private static List<RawDot> merge(List<RawDot> dots, double scale, int cap, Set<Cell> used) {
        var merged = new ArrayList<RawDot>();
        if (cap <= 0) return merged;
        for (RawDot raw : dots) {
            Vec point = HEAD_TILT.apply(raw.position.scale(scale));
            Cell cell = new Cell(Math.round(point.x / 0.026), Math.round(point.y / 0.026), Math.round(point.z / 0.026));
            if (!used.add(cell)) continue;
            merged.add(new RawDot(point, raw.rgb, raw.ring));
            if (merged.size() >= cap) break;
        }
        return merged;
    }

    static String resourcePath(String id) {
        int colon = id.indexOf(':');
        if (colon < 1 || colon == id.length() - 1) throw new IllegalArgumentException("invalid resource ID " + id);
        return "assets/" + id.substring(0, colon) + "/" + id.substring(colon + 1);
    }

    private static double blend(double a, double b, double t) { return a + (b - a) * t; }

    private static double number(JsonObject node, String key, double fallback) {
        return node != null && node.has(key) ? node.get(key).getAsDouble() : fallback;
    }

    private static Vec vector(JsonObject node, String key) {
        if (node == null || !node.has(key)) return Vec.ZERO;
        JsonArray a = node.getAsJsonArray(key);
        return new Vec(a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble());
    }

    enum RenderMode { LINES, HYBRID, DOTS }
    record Definition(Vec offset, Dot[] dots, Segment[] segments, RenderMode renderMode) {}
    record Dot(Vec position, Particle.DustOptions dust, boolean ring) {}
    record Segment(Vec a, Vec b, Particle.DustOptions dust) {}
    private record RawDot(Vec position, int rgb, boolean ring) {}
    private record RawSegment(Vec a, Vec b, int rgb) {}
    private record Pixel(int ix, int iy, double u, double v, int rgb) {}
    private record Raster(int cols, int rows, Pixel[] pixels) {}
    private record Surface(List<Dot> dots, List<RawSegment> segments, boolean ring, double radius) {}
    private record Cell(long x, long y, long z) {}

    record Vec(double x, double y, double z) {
        static final Vec ZERO = new Vec(0, 0, 0);
        Vec scale(double s) { return new Vec(x * s, y * s, z * s); }
        Vec plus(Vec v) { return new Vec(x + v.x, y + v.y, z + v.z); }
        Vec yaw(double c, double s) { return new Vec(x * c - z * s, y, x * s + z * c); }
    }

    record Transform(Vec origin, Matrix rotation, double scale) {
        Vec apply(Vec v) { return origin.plus(rotation.apply(v.scale(scale))); }
    }

    /** Right-handed local Y-X-Z rotations. World yaw is handled separately by Bukkit convention. */
    record Matrix(Vec x, Vec y, Vec z) {
        static final Matrix IDENTITY = new Matrix(new Vec(1, 0, 0), new Vec(0, 1, 0), new Vec(0, 0, 1));
        Vec apply(Vec p) { return x.scale(p.x).plus(y.scale(p.y)).plus(z.scale(p.z)); }
        Matrix multiply(Matrix m) { return new Matrix(apply(m.x), apply(m.y), apply(m.z)); }
        static Matrix rotation(double yaw, double pitch, double roll) {
            double cy = Math.cos(Math.toRadians(yaw)), sy = Math.sin(Math.toRadians(yaw));
            double cx = Math.cos(Math.toRadians(pitch)), sx = Math.sin(Math.toRadians(pitch));
            double cz = Math.cos(Math.toRadians(roll)), sz = Math.sin(Math.toRadians(roll));
            Matrix y = new Matrix(new Vec(cy, 0, -sy), new Vec(0, 1, 0), new Vec(sy, 0, cy));
            Matrix x = new Matrix(new Vec(1, 0, 0), new Vec(0, cx, sx), new Vec(0, -sx, cx));
            Matrix z = new Matrix(new Vec(cz, sz, 0), new Vec(-sz, cz, 0), new Vec(0, 0, 1));
            return y.multiply(x).multiply(z);
        }
    }
}

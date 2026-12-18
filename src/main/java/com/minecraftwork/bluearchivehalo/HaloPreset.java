package com.minecraftwork.bluearchivehalo;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Real halo definitions loaded from the same CSV used to build the resource pack. */
public final class HaloPreset {
    private static final Map<String, HaloPreset> PRESETS = new LinkedHashMap<String, HaloPreset>();

    public final String id;
    public final String academy;
    public final String character;
    public final String definition;
    public final int modelData;

    private HaloPreset(String id, String namespace, String academy, String character, int modelData) {
        this.id = id;
        this.academy = academy;
        this.character = character;
        this.definition = namespace + ":" + id;
        this.modelData = modelData;
    }

    static {
        load();
    }

    private static void load() {
        InputStream stream = HaloPreset.class.getClassLoader().getResourceAsStream("halo-presets.csv");
        if (stream == null) {
            throw new IllegalStateException("Missing halo-presets.csv from plugin resources");
        }
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line = reader.readLine();
            int modelData = 0;
            while ((line = reader.readLine()) != null) {
                if (line.trim().isEmpty()) {
                    continue;
                }
                String[] columns = line.split(",", 4);
                if (columns.length != 4) {
                    throw new IllegalStateException("Malformed halo preset row: " + line);
                }
                String id = columns[0].trim().toLowerCase(Locale.ROOT);
                HaloPreset preset = new HaloPreset(id, columns[1].trim(), columns[2].trim(),
                        columns[3].trim(), ++modelData);
                if (PRESETS.put(id, preset) != null) {
                    throw new IllegalStateException("Duplicate halo preset: " + id);
                }
            }
        } catch (IOException exception) {
            throw new IllegalStateException("Could not load halo-presets.csv", exception);
        }
    }

    public static HaloPreset get(String id) {
        return id == null ? null : PRESETS.get(id.toLowerCase(Locale.ROOT));
    }

    public static List<HaloPreset> all() {
        return Collections.unmodifiableList(new ArrayList<HaloPreset>(PRESETS.values()));
    }
}

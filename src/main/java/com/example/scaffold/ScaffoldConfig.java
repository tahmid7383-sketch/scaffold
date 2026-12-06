package com.example.scaffold;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public class ScaffoldConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path PATH = FabricLoader.getInstance().getConfigDir().resolve("scaffold.json");

    /** Master switch (also toggled by the keybind). */
    public boolean enabled = false;

    // ---- Sneak ----
    /** Automatically sneak when you reach the edge of a block. */
    public boolean autoSneak = true;
    /** How far ahead (blocks) to look for the edge. 0.3 = vanilla sneak edge. */
    public double edgeDistance = 0.3;

    // ---- Camera ----
    /** Look down like you are placing blocks while bridging. */
    public boolean lookDown = true;
    /** Pitch to look at (0 = straight ahead, 90 = straight down). */
    public float pitch = 80f;
    /** Max degrees per tick the camera turns. */
    public float rotationSpeed = 25f;
    /** Go back to your old pitch when you stop bridging. */
    public boolean restorePitch = true;

    // ---- Placing ----
    /** Place blocks for you. If false you right click yourself (assist only). */
    public boolean autoPlace = true;
    /** How far ahead (blocks) of your position to place. */
    public double extend = 0.3;
    /** Ticks between placements (20 ticks = 1 second). */
    public int placeDelay = 1;
    /** Allow placing while in the air (jump bridging). */
    public boolean placeInAir = false;
    /** Hold jump to tower upwards (places under you while in the air). */
    public boolean tower = true;
    /** Swing your arm when placing. */
    public boolean swingHand = true;

    // ---- Inventory / misc ----
    /** Switch to a hotbar block automatically when you reach an edge. */
    public boolean autoSwitchBlocks = false;
    /** Only act while holding the back (S) key (classic ninja/god bridging). */
    public boolean onlyWhenBackward = false;
    /** Show ON/OFF message above hotbar. */
    public boolean showMessages = true;

    public static ScaffoldConfig load() {
        try {
            if (Files.exists(PATH)) {
                try (Reader r = Files.newBufferedReader(PATH)) {
                    ScaffoldConfig c = GSON.fromJson(r, ScaffoldConfig.class);
                    if (c != null) { c.sanitize(); return c; }
                }
            }
        } catch (Exception ignored) { }
        ScaffoldConfig c = new ScaffoldConfig();
        c.save();
        return c;
    }

    public void save() {
        try (Writer w = Files.newBufferedWriter(PATH)) {
            GSON.toJson(this, w);
        } catch (Exception ignored) { }
    }

    public void sanitize() {
        edgeDistance = Math.max(0.0, Math.min(1.0, edgeDistance));
        pitch = Math.max(0f, Math.min(90f, pitch));
        rotationSpeed = Math.max(1f, Math.min(180f, rotationSpeed));
        extend = Math.max(0.0, Math.min(1.0, extend));
        placeDelay = Math.max(0, Math.min(20, placeDelay));
    }

    public static List<String> names() {
        List<String> out = new ArrayList<>();
        for (Field f : ScaffoldConfig.class.getFields()) {
            if (!Modifier.isStatic(f.getModifiers())) out.add(f.getName());
        }
        return out;
    }

    public String get(String name) throws Exception {
        return String.valueOf(ScaffoldConfig.class.getField(name).get(this));
    }

    /** @return null on success, otherwise an error message. */
    public String set(String name, String value) {
        try {
            Field f = ScaffoldConfig.class.getField(name);
            Class<?> t = f.getType();
            if (t == boolean.class) f.setBoolean(this, Boolean.parseBoolean(value));
            else if (t == int.class) f.setInt(this, Integer.parseInt(value));
            else if (t == float.class) f.setFloat(this, Float.parseFloat(value));
            else if (t == double.class) f.setDouble(this, Double.parseDouble(value));
            else return "Unsupported option type";
            sanitize();
            save();
            return null;
        } catch (NoSuchFieldException e) {
            return "Unknown option: " + name;
        } catch (Exception e) {
            return "Invalid value: " + value;
        }
    }
}

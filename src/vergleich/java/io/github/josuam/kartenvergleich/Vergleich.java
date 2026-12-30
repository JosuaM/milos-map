package io.github.josuam.kartenvergleich;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.function.Consumer;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.OptionalLong;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.InactivityFpsLimit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

/**
 * Fährt in einem normalen Spiel (kein Spieltest, volle Bildrate) immer dieselbe Strecke ab und misst: Start, Weltbeitritt, stehen,
 * fliegen, Ladezeiten der Karte (öffnen, herauszoomen, heranzoomen, wieder öffnen), schieben, zoomen, Speicher. Kennt keine der
 * Karten-Mods, bedient sie nur über ihre Kartentaste und die Maus. Dadurch läuft derselbe Ablauf mit genau einer Karten-Mod oder
 * ganz ohne: {@code ./gradlew runVergleich -Pmit=milo|xaero|nichts}, mit weiteren Mods (Modpack) {@code -PzusatzMods=<Ordner>}.
 * Alle Zahlen stehen am Ende auch in {@code ergebnis.json} im Spielordner; {@code tools/karte/messen.mjs} (Home) macht daraus
 * das Dokument. Die Datei enthält nur Technik (Mods, Grafikkarte, Fenster), keine Namen oder Pfade.
 */
public final class Vergleich implements ClientModInitializer {
    private interface Step { void run(Minecraft mc); }

    private static final com.sun.management.ThreadMXBean THREADS = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
    private static final com.sun.management.OperatingSystemMXBean OS = (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
    private static final String WITH = System.getProperty("vergleich.mit", "nichts");
    private static final ArrayDeque<Step> STEPS = new ArrayDeque<>();
    private static final JsonObject RESULT = new JsonObject(), PHASES = new JsonObject(), LOADS = new JsonObject();
    /** Die Taste, auf die beide Karten-Mods gelegt werden: sonst gewinnt im Modpack womöglich eine fremde Mod mit K oder M. */
    private static final int MAP_KEY = InputConstants.KEY_F8;
    private static long worldAsked;
    /** Raster des Mausrads von der Ausgangsstufe bis nah heran. */
    private static final int NEAR = Integer.getInteger("vergleich.nah", 6);
    private static int wait;
    private static boolean planned;

    private static final long[] FRAMES = new long[400_000];
    private static int frames;
    private static volatile long lastFrame;
    private static long cpuRender, cpuAll, allocated, gc, wall;
    private static volatile boolean measuring;

    @Override
    public void onInitializeClient() {
        boolean milo = FabricLoader.getInstance().isModLoaded("milos_map");
        boolean xaero = FabricLoader.getInstance().isModLoaded("xaerominimap") || FabricLoader.getInstance().isModLoaded("xaeroworldmap");
        if (milo != WITH.equals("milo") || xaero != WITH.equals("xaero")) {
            throw new IllegalStateException("Falsche Mods geladen für „" + WITH + "“: milos_map " + milo + ", Xaero " + xaero);
        }
        ClientTickEvents.END_CLIENT_TICK.register(Vergleich::tick);
        if (Boolean.getBoolean("vergleich.sparkerne")) slow();
        Thread game = Thread.currentThread(), watch = new Thread(() -> watch(game), "vergleich-ruckler");
        watch.setDaemon(true);
        watch.start();
    }

    /** Nur auf dem Mac: Das ganze Spiel läuft auf den sparsamen Kernen, je nach Aufgabe rund ein Drittel so schnell. */
    private static void slow() {
        try {
            int code = new ProcessBuilder("taskpolicy", "-b", "-p", Long.toString(ProcessHandle.current().pid())).inheritIO().start().waitFor();
            System.out.println("[Vergleich] Sparkerne: " + (code == 0 ? "an" : "ging nicht"));
        } catch (java.io.IOException | InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Hängt ein Bild länger als 40 ms, zeigt der Stapel des Spielthreads, woran. */
    private static void watch(Thread game) {
        long shown = 0;
        while (true) {
            try { Thread.sleep(5); } catch (InterruptedException e) { return; }
            long frame = lastFrame, since = System.nanoTime() - frame;
            if (!measuring || frame == shown || since < 40_000_000L) continue;
            shown = frame;
            StringBuilder stack = new StringBuilder("[Ruckler] " + WITH + ", schon " + since / 1_000_000 + " ms:");
            StackTraceElement[] all = game.getStackTrace();
            for (int i = 0; i < Math.min(14, all.length); i++) stack.append("\n    ").append(all[i]);
            System.out.println(stack);
        }
    }

    public static void frame() {
        long now = System.nanoTime();
        if (measuring && frames < FRAMES.length) FRAMES[frames++] = now - lastFrame;
        lastFrame = now;
        Minecraft mc = Minecraft.getInstance();
        // Fenster laufend umschalten (Absturzsuche): nur mit -Presize, es verfälscht jede Messung.
        if (Boolean.getBoolean("vergleich.resize") && mc.isGameLoadFinished() && ++resizes % 200 == 0 && resizes < 8000) {
            int i = resizes / 200 % 3;
            org.lwjgl.sdl.SDLVideo.SDL_SetWindowSize(mc.getWindow().handle(), i == 0 ? 854 : i == 1 ? 1600 : 1280, i == 0 ? 480 : i == 1 ? 900 : 720);
            System.out.println("RESIZE " + resizes);
            if (mc.level != null && mc.player != null && mc.gui.screen() == null) {
                if (System.getProperty("vergleich.mit").equals("milo")) mc.player.connection.sendCommand("map");
                else mc.gui.setScreen(new net.minecraft.client.gui.screens.PauseScreen(true));
                System.out.println("SCREEN " + resizes);
            }
        }
    }
    private static int resizes;

    private static void tick(Minecraft mc) {
        if (!planned) {
            // Beim allerersten Start steht die Frage nach der Bedienungshilfe davor.
            if (mc.gui.screen() != null && !(mc.gui.screen() instanceof TitleScreen) && mc.isGameLoadFinished() && ++wait > 40) mc.gui.setScreen(new TitleScreen());
            if (!(mc.gui.screen() instanceof TitleScreen) || !mc.isGameLoadFinished()) return;
            planned = true;
            RESULT.addProperty("start_bis_menue_ms", ManagementFactory.getRuntimeMXBean().getUptime());
            bindMapKey(mc);
            mc.options.enableVsync().set(false);
            mc.options.framerateLimit().set(260);
            mc.options.inactivityFpsLimit().set(InactivityFpsLimit.MINIMIZED);
            mc.options.pauseOnLostFocus = false; // sonst mäße ein Klick in ein anderes Fenster das Pausenmenü
            mc.options.renderDistance().set(Integer.getInteger("vergleich.sicht", 12));
            mc.options.tutorialStep = net.minecraft.client.tutorial.TutorialSteps.NONE;
            plan();
            worldAsked = System.nanoTime();
            mc.createWorldOpenFlows().createFreshLevel("vergleich",
                    new LevelSettings("vergleich", GameType.SPECTATOR, LevelSettings.DifficultySettings.DEFAULT, true, WorldDataConfiguration.DEFAULT),
                    WorldOptions.defaultWithRandomSeed().withSeed(OptionalLong.of(20261227L)), WorldPresets::createNormalWorldDimensions, mc.gui.screen());
            wait = 20;
            return;
        }
        if (mc.player == null || mc.level == null) return;
        if (!RESULT.has("welt_beitreten_ms")) RESULT.addProperty("welt_beitreten_ms", (System.nanoTime() - worldAsked) / 1_000_000);
        if (wait-- > 0) return;
        Step step = STEPS.poll();
        if (step != null) step.run(mc);
    }

    private static void then(int ticks, Step step) {
        STEPS.add(mc -> { step.run(mc); wait = ticks; });
    }

    private static void plan() {
        // Seit 26.x heißen die Regeln so; mit den alten Namen liefen Zeit und Regen weiter und das Bild änderte sich ständig.
        then(10, mc -> command(mc, "gamerule advance_time false"));
        then(10, mc -> command(mc, "gamerule advance_weather false"));
        then(20, mc -> command(mc, "weather clear"));
        then(300, mc -> { mc.gui.setScreen(null); command(mc, "tp @a 0 140 0 -90 40"); });
        measure("stehen", 120);
        STEPS.add(mc -> start());
        for (int i = 1; i <= 120; i++) {
            int x = i * 8;
            then(2, mc -> command(mc, "tp @a " + x + " 140 0 -90 40"));
        }
        STEPS.add(mc -> report(mc, "fliegen"));
        then(40, mc -> {});
        measure("danach stehen", 80);
        if (Boolean.getBoolean("vergleich.kurz")) {
            then(0, mc -> { write(mc); mc.stop(); });
            return;
        }
        loadTimes();
        then(0, mc -> { mc.gui.setScreen(null); start(); key(mc); });
        then(60, mc -> {});
        STEPS.add(mc -> report(mc, "Karte öffnen (3 s)"));
        then(40, mc -> picture(mc, "karte"));
        measure("Karte offen", 60);
        drag("Karte schieben");
        STEPS.add(mc -> { move(mc, 0.5, 0.5); start(); });
        for (int i = 0; i < 48; i++) {
            int dir = (i / 6) % 2 == 0 ? 1 : -1;
            then(2, mc -> mc.mouseHandler.onScroll(mc.getWindow().handle(), 0, dir));
        }
        STEPS.add(mc -> report(mc, "Karte zoomen"));
        then(40, mc -> picture(mc, "karte-zoom"));
        // Nah heran, wo unsere Karte räumlich zeichnet.
        for (int i = 0; i < NEAR; i++) then(2, mc -> mc.mouseHandler.onScroll(mc.getWindow().handle(), 0, 1));
        then(60, mc -> {});
        measure("nah stehen", 60);
        drag("nah schieben");
        then(40, mc -> picture(mc, "karte-nah"));
        if (WITH.equals("milo")) cutting();
        then(40, mc -> mc.gui.setScreen(null));
        then(10, mc -> picture(mc, "hud"));
        then(20, mc -> System.gc());
        then(0, mc -> {
            var memory = ManagementFactory.getMemoryMXBean();
            long peak = ManagementFactory.getMemoryPoolMXBeans().stream().filter(p -> p.getType() == java.lang.management.MemoryType.HEAP).mapToLong(p -> p.getPeakUsage().getUsed()).sum();
            System.out.printf("[Vergleich] %s | Heap-Spitze %d MB, Aufräumpausen im ganzen Lauf %d ms%n", WITH, peak >> 20, gcMillis());
            long direct = ManagementFactory.getPlatformMXBeans(java.lang.management.BufferPoolMXBean.class).stream().mapToLong(b -> Math.max(0, b.getMemoryUsed())).sum() >> 20;
            System.out.printf("[Vergleich] %s | Speicher nach Aufräumen: Heap %d MB, außerhalb %d MB, Direktpuffer %d MB%n", WITH,
                    memory.getHeapMemoryUsage().getUsed() >> 20, memory.getNonHeapMemoryUsage().getUsed() >> 20, direct);
            RESULT.addProperty("speicher_spitze_mb", peak >> 20);
            RESULT.addProperty("speicher_nach_aufraeumen_mb", memory.getHeapMemoryUsage().getUsed() >> 20);
            RESULT.addProperty("speicher_direktpuffer_mb", direct);
            RESULT.addProperty("aufraeumpausen_gesamt_ms", gcMillis());
            write(mc);
        });
        then(0, mc -> mc.stop());
    }

    /** Schieben wie ein Mensch: ziehen, absetzen, weiter; hin und zurück. */
    private static void drag(String name) {
        STEPS.add(mc -> start());
        for (int round = 0; round < 6; round++) {
            int dir = round % 2 == 0 ? 1 : -1;
            then(0, mc -> { move(mc, 0.5 - dir * 0.35, 0.5); button(mc, 1); });
            for (int i = 1; i <= 25; i++) {
                double at = 0.5 - dir * 0.35 + dir * 0.7 * i / 25;
                then(0, mc -> move(mc, at, 0.5));
            }
            then(0, mc -> button(mc, 0));
        }
        STEPS.add(mc -> report(mc, name));
    }

    /** Der Höhenregler, gezogen wie von Hand: alle zwei Ticks eine Stufe tiefer. Xaero hat nichts Vergleichbares. */
    private static void cutting() {
        STEPS.add(mc -> start());
        for (int i = 0; i < 40; i++) {
            int y = 100 - i;
            then(2, mc -> {
                try {
                    var cut = mc.gui.screen().getClass().getDeclaredMethod("cutAt", Integer.class);
                    cut.setAccessible(true);
                    cut.invoke(mc.gui.screen(), y);
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            });
        }
        STEPS.add(mc -> report(mc, "Höhenregler ziehen"));
        then(40, mc -> picture(mc, "karte-schnitt"));
    }

    /**
     * Wie lange es dauert, bis die offene Karte fertig ist: nach dem Anstoß wird der Bildschirm Takt für Takt verkleinert
     * abgegriffen, bis er sich 2 Sekunden nicht mehr ändert; es zählt die letzte Änderung. Das misst jede Karten-Mod gleich,
     * ohne sie zu kennen. Auflösung etwa 50 bis 100 ms. Ein laufendes Bild (Animation) endet nach 30 s mit „nicht fertig“.
     */
    private static void loadTimes() {
        then(0, mc -> mc.gui.setScreen(null));
        then(20, mc -> {});
        settle("Karte erstmals öffnen", Vergleich::key);
        settle("herauszoomen", mc -> scroll(mc, -1, 4));
        settle("wieder heran", mc -> scroll(mc, 1, 4));
        settle("nah heranzoomen", mc -> scroll(mc, 1, NEAR));
        settle("wieder zurück", mc -> scroll(mc, -1, NEAR));
        then(20, mc -> mc.gui.setScreen(null));
        settle("Karte wieder öffnen", Vergleich::key);
        then(10, mc -> mc.gui.setScreen(null));
        then(20, mc -> {});
    }

    private static void settle(String name, Consumer<Minecraft> trigger) {
        STEPS.add(mc -> {
            trigger.accept(mc);
            STEPS.addFirst(new Settle(name));
        });
    }

    private static final class Settle implements Step {
        private static final long QUIET = 2_000_000_000L, LIMIT = 30_000_000_000L;
        private final String name;
        private final long start = System.nanoTime();
        private long lastChange = start;
        private int[] last;
        private boolean pending;

        Settle(String name) { this.name = name; }

        @Override
        public void run(Minecraft mc) {
            long now = System.nanoTime();
            boolean done = last != null && now - lastChange > QUIET;
            if (done || now - start > LIMIT) {
                long ms = (lastChange - start) / 1_000_000;
                if (done) LOADS.addProperty(name, ms);
                else LOADS.add(name, com.google.gson.JsonNull.INSTANCE);
                System.out.println("[Vergleich] " + WITH + " | Ladezeit " + name + ": " + (done ? ms + " ms" : "nach 30 s noch nicht ruhig"));
                return;
            }
            STEPS.addFirst(this);
            if (pending) return;
            pending = true;
            RenderTarget target = mc.gameRenderer.mainRenderTarget();
            int divisor = 20;
            while (target.width % divisor != 0 || target.height % divisor != 0) divisor--;
            Screenshot.takeScreenshot(target, divisor, image -> {
                try (image) {
                    int[] pixels = image.getPixels();
                    if (last == null || differs(pixels, last)) lastChange = now;
                    last = pixels;
                }
                pending = false;
            });
        }

        /** Mehr als 0,3 % deutlich andere Bildpunkte (kleine Marker und der eigene Kopf zählen so nicht). */
        private static boolean differs(int[] a, int[] b) {
            if (a.length != b.length) return true;
            int changed = 0;
            for (int i = 0; i < a.length; i++) {
                int d = Math.abs((a[i] & 255) - (b[i] & 255)) + Math.abs((a[i] >> 8 & 255) - (b[i] >> 8 & 255))
                        + Math.abs((a[i] >> 16 & 255) - (b[i] >> 16 & 255));
                if (d > 24) changed++;
            }
            return changed > a.length * 0.003;
        }
    }

    private static void scroll(Minecraft mc, int direction, int notches) {
        move(mc, 0.5, 0.5);
        for (int i = 0; i < notches; i++) mc.mouseHandler.onScroll(mc.getWindow().handle(), 0, direction);
    }

    private static void bindMapKey(Minecraft mc) {
        String wanted = WITH.equals("milo") ? "key.milos_map.open" : "gui.xaero_open_map";
        for (KeyMapping mapping : mc.options.keyMappings) {
            if (mapping.getName().equals(wanted)) mapping.setKey(InputConstants.Type.KEYBOARD.getOrCreate(MAP_KEY));
        }
        KeyMapping.resetMapping();
    }

    private static void write(Minecraft mc) {
        var window = mc.getWindow();
        var device = RenderSystem.getDevice().getDeviceInfo();
        JsonObject game = new JsonObject();
        game.addProperty("grafikkarte", device.name());
        game.addProperty("grafikschnittstelle", device.backendName());
        game.addProperty("treiber", device.driverInfo());
        game.addProperty("java", System.getProperty("java.version"));
        game.addProperty("speicher_grenze_mb", Runtime.getRuntime().maxMemory() >> 20);
        game.addProperty("fenster", window.getWidth() + " x " + window.getHeight());
        game.addProperty("gui_skalierung", window.getGuiScale());
        game.addProperty("sichtweite_chunks", mc.options.renderDistance().get());
        JsonArray mods = new JsonArray();
        FabricLoader.getInstance().getAllMods().stream()
                .filter(m -> m.getContainingMod().isEmpty() && !m.getMetadata().getId().equals("java"))
                .map(m -> m.getMetadata().getId() + " " + m.getMetadata().getVersion().getFriendlyString())
                .filter(m -> !m.startsWith("kartenvergleich ")).sorted().forEach(mods::add);
        game.add("mods", mods);
        RESULT.addProperty("mit", WITH);
        RESULT.add("spiel", game);
        RESULT.add("abschnitte", PHASES);
        RESULT.add("ladezeiten_ms", LOADS);
        try {
            Files.writeString(mc.gameDirectory.toPath().resolve("ergebnis.json"),
                    new GsonBuilder().setPrettyPrinting().serializeNulls().create().toJson(RESULT), StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void measure(String name, int ticks) {
        then(ticks, mc -> start());
        STEPS.add(mc -> report(mc, name));
    }

    private static void start() {
        frames = 0;
        wall = System.nanoTime();
        cpuRender = THREADS.getCurrentThreadCpuTime();
        cpuAll = OS.getProcessCpuTime();
        allocated = THREADS.getTotalThreadAllocatedBytes();
        gc = gcMillis();
        measuring = true;
    }

    private static void report(Minecraft mc, String name) {
        measuring = false;
        double seconds = (System.nanoTime() - wall) / 1e9;
        long[] sorted = Arrays.copyOf(FRAMES, frames);
        Arrays.sort(sorted);
        double render = (THREADS.getCurrentThreadCpuTime() - cpuRender) / 1e9, all = (OS.getProcessCpuTime() - cpuAll) / 1e9;
        JsonObject phase = new JsonObject();
        phase.addProperty("fps", round(frames / seconds));
        phase.addProperty("bild_ms", round(seconds * 1000 / Math.max(1, frames)));
        phase.addProperty("bild_95_ms", round(at(sorted, 0.95)));
        phase.addProperty("bild_99_ms", round(at(sorted, 0.99)));
        phase.addProperty("bild_max_ms", round(at(sorted, 1)));
        phase.addProperty("spielthread_ms", round(render * 1000 / Math.max(1, frames)));
        phase.addProperty("uebrige_threads_prozent", round((all - render) / seconds * 100));
        phase.addProperty("angelegt_mb_je_s", round((THREADS.getTotalThreadAllocatedBytes() - allocated) / 1048576.0 / seconds));
        PHASES.add(name, phase);
        System.out.printf("[Vergleich] %s | %s: %.0f FPS, Bild Mittel %.2f / 95%% %.2f / 99%% %.2f / max %.0f ms; Spielthread %.2f ms je Bild, %.0f %%; übrige Threads %.0f %%; angelegt %.0f MB/s, GC %d ms%n",
                WITH, name, frames / seconds, seconds * 1000 / Math.max(1, frames), at(sorted, 0.95), at(sorted, 0.99), at(sorted, 1),
                render * 1000 / Math.max(1, frames), render / seconds * 100, (all - render) / seconds * 100,
                (THREADS.getTotalThreadAllocatedBytes() - allocated) / 1048576.0 / seconds, gcMillis() - gc);
    }

    private static double round(double value) {
        return Math.round(value * 100) / 100.0;
    }

    private static double at(long[] sorted, double part) {
        return sorted.length == 0 ? 0 : sorted[(int) Math.min(sorted.length - 1, sorted.length * part)] / 1e6;
    }

    private static long gcMillis() {
        return ManagementFactory.getGarbageCollectorMXBeans().stream().mapToLong(GarbageCollectorMXBean::getCollectionTime).sum();
    }

    private static void command(Minecraft mc, String line) {
        var server = mc.getSingleplayerServer();
        server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), line));
    }

    private static void key(Minecraft mc) {
        KeyEvent event = new KeyEvent(MAP_KEY, 0, 0, false);
        mc.keyboardHandler.keyPress(mc.getWindow().handle(), InputConstants.PRESS, event);
        mc.keyboardHandler.keyPress(mc.getWindow().handle(), InputConstants.RELEASE, event);
    }

    private static void move(Minecraft mc, double x, double y) {
        double px = x * mc.getWindow().getScreenWidth(), py = y * mc.getWindow().getScreenHeight();
        mc.mouseHandler.onMove(mc.getWindow().handle(), px, py, 0, 0);
    }

    private static void button(Minecraft mc, int action) {
        mc.mouseHandler.onButton(mc.getWindow().handle(), new MouseButtonInfo(0, 0), action);
    }

    private static void picture(Minecraft mc, String name) {
        // Steht wirklich die Karte offen? Eine Begrüßung davor machte die Zahlen wertlos.
        System.out.println("[Vergleich] " + WITH + " | " + name + " zeigt " + (mc.gui.screen() == null ? "das Spiel" : mc.gui.screen().getClass().getSimpleName()));
        String map = WITH.equals("milo") ? "MapScreen" : WITH.equals("xaero") ? "GuiMap" : null;
        if (map != null && name.startsWith("karte") && (mc.gui.screen() == null || !mc.gui.screen().getClass().getSimpleName().equals(map))) {
            throw new IllegalStateException("Statt der Karte ist ein anderes Fenster offen, die Zahlen wären wertlos");
        }
        Screenshot.grab(mc.gameDirectory, WITH + "-" + name + ".png", mc.gameRenderer.mainRenderTarget(), 1, text -> {});
    }
}

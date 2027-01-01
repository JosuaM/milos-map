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
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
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
    private static final java.lang.management.MemoryMXBean MEMORY = ManagementFactory.getMemoryMXBean();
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
    private static long netzUp = -1, netzDown = -1;
    private static long phaseHeap, phaseDirect, phaseGcCount;
    private static volatile long heapPeak, heapCommittedPeak, nonHeapPeak, directPeak, footprintPeak;
    private static volatile boolean measuring;

    @Override
    public void onInitializeClient() {
        boolean milo = FabricLoader.getInstance().isModLoaded("milos_map");
        boolean xaero = FabricLoader.getInstance().isModLoaded("xaerominimap") || FabricLoader.getInstance().isModLoaded("xaeroworldmap");
        if (milo != WITH.equals("milo") || xaero != WITH.equals("xaero")) {
            throw new IllegalStateException("Falsche Mods geladen für „" + WITH + "“: milos_map " + milo + ", Xaero " + xaero);
        }
        ClientTickEvents.END_CLIENT_TICK.register(Vergleich::tick);
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> captureLocate(message));
        if (Boolean.getBoolean("vergleich.sparkerne")) slow();
        Thread game = Thread.currentThread(), watch = new Thread(() -> watch(game), "vergleich-ruckler");
        watch.setDaemon(true);
        watch.start();
        Thread memory = new Thread(Vergleich::memory, "vergleich-speicher");
        memory.setDaemon(true);
        memory.start();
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

    /** Misst den Speicher als fortlaufende Stichprobe: Die Einzel-Spitzen der Heap-Teile zu addieren wäre sonst ein falsch hoher Wert. */
    private static void memory() {
        while (true) {
            sampleMemory();
            try { Thread.sleep(25); } catch (InterruptedException e) { return; }
        }
    }

    private static void sampleMemory() {
        var heap = MEMORY.getHeapMemoryUsage();
        long heapUsed = heap.getUsed(), heapCommitted = heap.getCommitted();
        long nonHeap = MEMORY.getNonHeapMemoryUsage().getUsed(), direct = directBytes();
        heapPeak = Math.max(heapPeak, heapUsed);
        heapCommittedPeak = Math.max(heapCommittedPeak, heapCommitted);
        nonHeapPeak = Math.max(nonHeapPeak, nonHeap);
        directPeak = Math.max(directPeak, direct);
        footprintPeak = Math.max(footprintPeak, heapUsed + nonHeap + direct);
    }

    private static long directBytes() {
        return ManagementFactory.getPlatformMXBeans(java.lang.management.BufferPoolMXBean.class).stream().mapToLong(b -> Math.max(0, b.getMemoryUsed())).sum();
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
        botTick(mc);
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
        then(10, mc -> command(mc, "gamemode creative @a"));
        then(10, mc -> command(mc, "gamerule keep_inventory true"));
        // Unverwundbar gegen Lava und Sturz: Ein Todesfall mitten im Lauf würde die Strecke verstellen, gemessen wird die Last.
        then(10, mc -> command(mc, "effect give @a minecraft:resistance infinite 4 true"));
        then(10, mc -> command(mc, "effect give @a minecraft:saturation infinite 0 true"));
        then(10, mc -> connectShare(mc));
        then(280, mc -> { mc.gui.setScreen(null); keysOff(mc); command(mc, "tp @a 0 140 0 -90 40"); });
        measure("stehen", 120);

        // Ein echtes Dorf suchen (festgelegter Samen: immer dasselbe) und hinreisen.
        then(10, mc -> {
            locating = true;
            mc.player.connection.sendCommand("locate structure minecraft:village_plains");
        });
        behave(new WaitLocate());
        then(80, mc -> command(mc, "tp @a " + dorfX() + " 160 " + dorfZ() + " -90 30"));
        measure("dorf stehen", 140);
        // Tiere und Dorfbewohner, die sich selbst bewegen — wie im echten Spiel.
        then(10, mc -> spawnTiere(mc));
        measure("dorf mit tieren", 180);
        // Die Bots kommen dazu: Cluster baut und gräbt im Dorf, Verstreute laden ferne Chunks.
        then(10, mc -> spawnBots(mc));
        then(70, mc -> activateBots(mc));
        measure("dorf mit bots", 180);
        pictureStep("dorf");

        // Bauen und sofort wieder abbauen, mit echter Hand und echtem Blick — wie ein Spieler am Bauplatz.
        then(10, mc -> command(mc, "item replace entity @a weapon.mainhand with minecraft:stone 64"));
        measureBehavior("bauen und abbauen", new BuildBreak(), 15);
        keysOffStep();

        // TNT: zwei Wellen, gezündet wie beim TNT-Abbau. Viele Blockänderungen auf einmal.
        then(10, mc -> placeTnt(mc));
        then(10, mc -> lightTnt(mc));
        measure("tnt-explosion", 380);
        then(10, mc -> placeTnt(mc));
        then(10, mc -> lightTnt(mc));
        measure("tnt zweite welle", 300);

        // Bergbau wie von Hand: unten in eine Treppe graben, Effizienz-Spitzhacke, Überleben-Modus.
        then(10, mc -> {
            command(mc, "gamemode survival @a");
            command(mc, "item replace entity @a weapon.mainhand with minecraft:netherite_pickaxe");
            command(mc, "effect give @a minecraft:haste infinite 1 true");
        });
        measureBehavior("bergbau von hand", new Mine(), 20);
        keysOffStep();
        then(10, mc -> {
            command(mc, "gamemode creative @a");
            command(mc, "effect clear @a minecraft:haste");
            command(mc, "tp @a " + (dorfX() + 30) + " 150 " + dorfZ() + " -90 0");
        });

        // Große Karte aufdecken: schnell und weit fliegen wie mit Elytra, in weiten Zügen mit Richtungswechseln.
        then(10, mc -> command(mc, "attribute @s minecraft:flying_speed base set 0.12"));
        measureBehavior("große karte aufdecken 1", new Flight(1200, 1), 60);
        measureBehavior("große karte aufdecken 2", new Flight(1200, 2), 60);
        measureBehavior("große karte aufdecken 3", new Flight(1200, 3), 60);
        keysOffStep();
        measure("nach dem flug stehen", 100);

        if (Boolean.getBoolean("vergleich.kurz")) {
            then(0, mc -> { write(mc); mc.stop(); });
            return;
        }

        // Die Karte so benutzen wie ein Spieler: aufmachen, suchen, ranzoom, wegzoom, wieder weiterspielen.
        // Ohne Karten-Mod gibt es keine Karte: Der Lauf „nichts" misst nur das Spiel selbst und endet hier.
        if (!WITH.equals("nichts")) {
            loadTimes();
            then(0, mc -> { mc.gui.setScreen(null); start(); key(mc); });
            then(60, mc -> {});
            STEPS.add(mc -> report(mc, "Karte öffnen (3 s)"));
            then(40, mc -> picture(mc, "karte"));
            measure("Karte offen", 60);
            drag("Karte schieben", 42);
            zoomBurst("Karte zoomen", 48, 11);
            then(40, mc -> picture(mc, "karte-zoom"));
            // Nah heran, wo unsere Karte räumlich zeichnet.
            for (int i = 0; i < NEAR; i++) then(2, mc -> mc.mouseHandler.onScroll(mc.getWindow().handle(), 0, 1));
            then(60, mc -> {});
            measure("nah stehen", 60);
            drag("nah schieben", 43);
            then(40, mc -> picture(mc, "karte-nah"));
            if (WITH.equals("milo")) cutting();
            then(40, mc -> mc.gui.setScreen(null));
            then(10, mc -> picture(mc, "hud"));
            // Weiterspielen mit geschlossener Karte, dann noch einmal auf: so handhabt man das im Spiel wirklich.
            measureBehavior("weiterspielen nach der karte", new Flight(300, 4), 20);
            keysOffStep();
        }
        then(20, mc -> System.gc());
        then(40, mc -> {});
        then(0, mc -> {
            sampleMemory();
            var heap = MEMORY.getHeapMemoryUsage();
            long nonHeap = MEMORY.getNonHeapMemoryUsage().getUsed(), direct = directBytes();
            long uptime = ManagementFactory.getRuntimeMXBean().getUptime(), gcTime = gcMillis(), gcCount = gcCount();
            System.out.printf("[Vergleich] %s | Heap-Spitze %d/%d MB (reserviert %d MB), Direktpuffer %d MB, Java-Fußabdruck etwa %d MB, GC %d ms bei %d Läufen%n",
                    WITH, heapPeak >> 20, Runtime.getRuntime().maxMemory() >> 20, heapCommittedPeak >> 20, directPeak >> 20, footprintPeak >> 20, gcTime, gcCount);
            JsonObject memory = new JsonObject();
            memory.addProperty("heap_spitze_mb", heapPeak >> 20);
            memory.addProperty("heap_ende_mb", heap.getUsed() >> 20);
            memory.addProperty("heap_reserviert_spitze_mb", heapCommittedPeak >> 20);
            memory.addProperty("heap_grenze_mb", Runtime.getRuntime().maxMemory() >> 20);
            memory.addProperty("heap_auslastung_spitze_prozent", round(heapPeak * 100.0 / Runtime.getRuntime().maxMemory()));
            memory.addProperty("nonheap_spitze_mb", nonHeapPeak >> 20);
            memory.addProperty("nonheap_ende_mb", nonHeap >> 20);
            memory.addProperty("direktpuffer_spitze_mb", directPeak >> 20);
            memory.addProperty("direktpuffer_ende_mb", direct >> 20);
            memory.addProperty("fussabdruck_spitze_mb", footprintPeak >> 20);
            memory.addProperty("fussabdruck_ende_mb", (heap.getUsed() + nonHeap + direct) >> 20);
            memory.addProperty("threads_spitze", THREADS.getPeakThreadCount());
            memory.addProperty("gc_anzahl", gcCount);
            memory.addProperty("gc_ms", gcTime);
            memory.addProperty("gc_anteil_prozent", round(gcTime * 100.0 / Math.max(1, uptime)));
            RESULT.add("speicher", memory);
            RESULT.addProperty("speicher_spitze_mb", heapPeak >> 20);
            RESULT.addProperty("speicher_nach_aufraeumen_mb", heap.getUsed() >> 20);
            RESULT.addProperty("speicher_direktpuffer_mb", direct >> 20);
            RESULT.addProperty("aufraeumpausen_gesamt_ms", gcTime);
            RESULT.addProperty("abgeschlossen", true);
            write(mc);
        });
        then(0, mc -> mc.stop());
    }

    // ----- Echte Spielereingaben -------------------------------------------------------------------------------------------

    private interface Behavior { boolean tick(Minecraft mc); }

    /** Ein Schritt, der sich selbst wieder vorn einreiht, bis er fertig ist — läuft also Takt für Takt. */
    private static void behave(Behavior b) {
        STEPS.add(new Step() {
            @Override
            public void run(Minecraft mc) {
                if (mc.player == null || mc.level == null) { STEPS.addFirst(this); return; }
                boolean fertig;
                try {
                    fertig = b.tick(mc);
                } catch (RuntimeException e) {
                    System.out.println("[Vergleich] Verhalten bricht ab: " + e);
                    fertig = true;
                }
                if (!fertig) STEPS.addFirst(this);
            }
        });
    }

    /** Misst ein Verhalten über die Uhr statt über Ticks: Takt für Takt handeln, nach {@code seconds} Sekunden Bericht. */
    private static void measureBehavior(String name, Behavior b, int seconds) {
        STEPS.add(mc -> start());
        STEPS.add(new Step() {
            // Erst beim ersten Lauf die Uhr stellen: Die Schritte werden schon beim Planen gebaut, Minuten bevor sie dran sind.
            private long ende;
            private boolean erledigt;
            @Override
            public void run(Minecraft mc) {
                if (ende == 0) ende = System.nanoTime() + seconds * 1_000_000_000L;
                if (!erledigt && mc.player != null && mc.level != null) {
                    try {
                        erledigt = b.tick(mc);
                    } catch (RuntimeException e) {
                        System.out.println("[Vergleich] Verhalten bricht ab: " + e);
                        erledigt = true;
                    }
                }
                if (!erledigt && System.nanoTime() < ende) { STEPS.addFirst(this); return; }
                keysOff(mc);
                report(mc, name);
            }
        });
    }

    private static void hold(Minecraft mc, KeyMapping k, boolean down) {
        if (k.isDown() != down) k.setDown(down);
    }

    private static void keysOff(Minecraft mc) {
        var o = mc.options;
        for (KeyMapping k : new KeyMapping[] {o.keyUp, o.keyDown, o.keyLeft, o.keyRight, o.keyJump, o.keyShift, o.keySprint, o.keyAttack, o.keyUse}) hold(mc, k, false);
    }

    private static void keysOffStep() {
        then(0, Vergleich::keysOff);
    }

    private static void face(Minecraft mc, double yaw, double pitch) {
        mc.player.setYRot((float) yaw);
        mc.player.setXRot((float) pitch);
        mc.player.setYHeadRot((float) yaw);
    }

    /** Fliegen wie ein Spieler mit Elytra oder Kreativflug: lange Züge, dazwischen Richtungswechsel, mal höher, mal tiefer. */
    private static final class Flight implements Behavior {
        private final int ticks, serie;
        private int t;
        private double yaw;
        private final java.util.Random zufall;
        Flight(int ticks, int serie) {
            this.ticks = ticks;
            this.serie = serie;
            this.zufall = new java.util.Random(7300 + serie);
            this.yaw = -90 + serie * 137;
        }
        @Override
        public boolean tick(Minecraft mc) {
            if (mc.player.getAbilities().mayfly && !mc.player.getAbilities().flying) mc.player.getAbilities().flying = true;
            hold(mc, mc.options.keyUp, true);
            hold(mc, mc.options.keySprint, true);
            // Alle paar Sekunden sanft die Richtung wechseln wie ein Suchender, dazwischen geradeaus.
            if (t % 90 == 70) yaw += 20 + zufall.nextDouble() * 70;
            if (t % 90 == 0) yaw += zufall.nextDouble() * 12 - 6;
            // Höhe: meist leicht sinkend vornüber, ab und zu ein Stück hoch oder runter.
            double pitch = 8;
            if (t % 140 < 25) pitch = -14;
            else if (t % 140 > 115) pitch = 26;
            face(mc, yaw, pitch);
            return ++t >= ticks;
        }
    }

    /** Bauen und Abbauen am Bauplatz: in die Hand nehmen, setzen, wieder wegschlagen — so wie man einen Wall hochzieht. */
    private static final class BuildBreak implements Behavior {
        private int t;
        @Override
        public boolean tick(Minecraft mc) {
            double yaw = -90 + (t / 80) * 45;
            face(mc, yaw, 34);
            boolean setzen = (t / 10) % 2 == 0;
            hold(mc, mc.options.keyUse, setzen);
            hold(mc, mc.options.keyAttack, !setzen);
            hold(mc, mc.options.keyUp, t % 80 > 60);
            return ++t >= 300;
        }
    }

    /** Von Hand eine Treppe in die Tiefe graben: Blick nach unten vorn, Spitzhacke schwingt ohne Pause, dabei vorwärts. */
    private static final class Mine implements Behavior {
        private int t;
        private double yaw = -90;
        @Override
        public boolean tick(Minecraft mc) {
            if (t % 120 == 110) yaw += 90; // wie ein Spieler, der die Richtung des Stollens wechselt
            face(mc, yaw, 62);
            hold(mc, mc.options.keyAttack, true);
            hold(mc, mc.options.keyUp, true);
            hold(mc, mc.options.keySprint, false);
            return ++t >= 400;
        }
    }

    /** Wartet, bis das Dorf gefunden ist (die Antwort des Spiels auf „locate“), höchstens 15 s. */
    private static final class WaitLocate implements Behavior {
        private int t;
        @Override
        public boolean tick(Minecraft mc) {
            return village != null || ++t > 300;
        }
    }

    private static int[] village;
    private static volatile boolean locating;
    /** Kein Dorf in der Nähe gefunden (sollte nicht vorkommen): eine Stelle 1500 Blöcke weiter, die Tiere kommen trotzdem. */
    private static int dorfX() { return village != null ? village[0] : 1500; }
    private static int dorfZ() { return village != null ? village[1] : 0; }

    private static void captureLocate(net.minecraft.network.chat.Component message) {
        if (!locating) return;
        var m = java.util.regex.Pattern.compile("\\[(-?\\d+), ~, (-?\\d+)\\]").matcher(message.getString());
        if (m.find()) {
            village = new int[] {Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))};
            locating = false;
            System.out.println("[Vergleich] " + WITH + " | Dorf gefunden: " + village[0] + " " + village[1]);
        }
    }

    /** Tiere und Bewohner rund ums Dorf, die sich von selbst bewegen: echte Lebewesen-Last wie im Spiel. */
    private static void spawnTiere(Minecraft mc) {
        int x = dorfX(), z = dorfZ();
        String[] arten = {"sheep", "sheep", "sheep", "cow", "cow", "cow", "pig", "pig", "chicken", "chicken",
                "villager", "villager", "villager", "villager", "villager", "villager", "horse", "cat", "zombie", "zombie"};
        for (int i = 0; i < arten.length; i++) {
            int dx = (i * 37 % 41) - 20, dz = (i * 23 % 41) - 20;
            command(mc, "summon minecraft:" + arten[i] + " " + (x + dx) + " 150 " + (z + dz));
        }
    }

    // ----- Bots (Carpet): echte zweite Spieler auf dem Server --------------------------------------------------------------

    private static final String[] CLUSTER = {"Beate", "Bjarne", "Bodo", "Britta", "Bruno", "Bernd", "Bela", "Bente"};
    private static final String[] SCATTER = {"Sven", "Sara", "Sofia", "Simon"};
    private static int botTakt = -1;
    private static final int[][] scatterPos = new int[SCATTER.length][2];

    private static void spawnBots(Minecraft mc) {
        int x = dorfX(), z = dorfZ();
        for (int i = 0; i < CLUSTER.length; i++) {
            command(mc, "player " + CLUSTER[i] + " spawn");
            int dx = (i * 13 % 25) - 12, dz = (i * 17 % 25) - 12;
            command(mc, "tp " + CLUSTER[i] + " " + (x + dx) + " 150 " + (z + dz));
        }
        for (int i = 0; i < SCATTER.length; i++) {
            command(mc, "player " + SCATTER[i] + " spawn");
            // Die Verstreuten starten weit weg in je einer Himmelsrichtung und ziehen dann immer weiter hinaus.
            scatterPos[i][0] = x + (i % 2 == 0 ? 900 : -900) * (i < 2 ? 1 : 2);
            scatterPos[i][1] = z + (i % 2 == 0 ? -700 : 700);
            command(mc, "tp " + SCATTER[i] + " " + scatterPos[i][0] + " 120 " + scatterPos[i][1]);
        }
    }

    /** Nachdem die Bots stehen (ein paar Sekunden nach dem Spawn): Werkzeug in die Hand und Daueraktionen. */
    private static void activateBots(Minecraft mc) {
        for (String n : CLUSTER) {
            command(mc, "item replace entity " + n + " weapon.mainhand with minecraft:dirt 64");
            command(mc, "player " + n + " use continuous");
        }
        for (int i = 0; i < CLUSTER.length; i += 2) command(mc, "player " + CLUSTER[i] + " jump continuous");
        botTakt = 0;
    }

    /** Läuft bei jedem Tick neben der Strecke her: die Bots bleiben in Bewegung, egal welcher Abschnitt gerade misst. */
    private static void botTick(Minecraft mc) {
        if (botTakt < 0) return;
        botTakt++;
        // Cluster: alle paar Sekunden wechselt einer zwischen Setzen und Abbauen, einer hüpft, alle wuseln ums Dorf.
        if (botTakt % 70 == 0) {
            String n = CLUSTER[(botTakt / 70) % CLUSTER.length];
            command(mc, "player " + n + " stop");
            command(mc, "player " + n + (((botTakt / 70) % 2 == 0) ? " attack continuous" : " use continuous"));
        }
        if (botTakt % 90 == 30) command(mc, "player " + CLUSTER[(botTakt / 90) % CLUSTER.length] + " jump");
        // Verstreute: ziehen mit je eigenem Kurs weiter hinaus und laden dabei neue Chunks wie reisende Spieler.
        if (botTakt % 30 == 0) {
            for (int i = 0; i < SCATTER.length; i++) {
                scatterPos[i][0] += (i % 2 == 0 ? 11 : -13);
                scatterPos[i][1] += (i < 2 ? 7 : -9);
                command(mc, "tp " + SCATTER[i] + " " + scatterPos[i][0] + " 120 " + scatterPos[i][1]);
            }
        }
    }

    // ----- TNT --------------------------------------------------------------------------------------------------------------

    private static void placeTnt(Minecraft mc) {
        int x = dorfX() + 90, z = dorfZ() + 60;
        int y = bodenHoehe(mc, x, z);
        for (int gx = 0; gx < 6; gx++) for (int gz = 0; gz < 3; gz++) {
            command(mc, "setblock " + (x + gx * 5) + " " + y + " " + (z + gz * 5) + " minecraft:tnt");
        }
    }

    private static void lightTnt(Minecraft mc) {
        int x = dorfX() + 90, z = dorfZ() + 60;
        int y = bodenHoehe(mc, x, z);
        // Feuer auf drei Ecken: die Kettenreaktion läuft wie beim echten Zünden durch die Reihen.
        for (int[] eck : new int[][] {{0, 0}, {25, 0}, {12, 10}}) {
            command(mc, "setblock " + (x + eck[0]) + " " + (y + 1) + " " + (z + eck[1]) + " minecraft:fire");
        }
    }

    /** Die Höhe des Bodens aus der Sicht des Spiels; 70, solange der Chunk noch fehlt. */
    private static int bodenHoehe(Minecraft mc, int x, int z) {
        if (mc.level == null) return 70;
        return mc.level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, x, z);
    }

    private static void pictureStep(String name) {
        then(5, mc -> picture(mc, name));
    }

    /** Der Zoom wie von Hand: ein Stoß von ein bis drei Rastern, kurze Pause, weiter — nicht der gleichmäßige Maschinentakt. */
    private static void zoomBurst(String name, int rasters, int serie) {
        STEPS.add(mc -> { move(mc, 0.5, 0.5); start(); });
        var zufall = new java.util.Random(9100 + serie);
        int dir = 1, getan = 0;
        while (getan < rasters) {
            int stoss = 1 + zufall.nextInt(3);
            for (int k = 0; k < stoss && getan < rasters; k++, getan++) {
                int d = dir;
                then(1, mc -> mc.mouseHandler.onScroll(mc.getWindow().handle(), 0, d));
            }
            if (getan == rasters / 2) dir = -1; // mitten drin wieder ein Stück zurück, wie ein Suchender
            int pause = 4 + zufall.nextInt(14);
            then(pause, mc -> {});
        }
        STEPS.add(mc -> report(mc, name));
    }

    // ----- Gemeinschaftskarte (nur Milo’s Map hat sie): verbinden und Datenverkehr mitzählen --------------------------------

    private static void connectShare(Minecraft mc) {
        String file = System.getProperty("vergleich.teilen");
        if (file == null || !WITH.equals("milo")) return;
        try {
            String line = Files.readString(java.nio.file.Path.of(file)).trim();
            Class<?> settings = Class.forName("io.github.josuam.milosmap.Settings");
            settings.getField("enabled").setBoolean(null, true);
            settings.getField("view").setBoolean(null, true);
            Class<?> client = Class.forName("io.github.josuam.milosmap.share.ShareClient");
            client.getMethod("share", boolean.class, String.class).invoke(null, true, line);
            System.out.println("[Vergleich] Gemeinschaftskarte: verbinden angestoßen");
        } catch (Exception e) {
            System.out.println("[Vergleich] Gemeinschaftskarte ging nicht: " + e);
        }
    }

    /** Gesendete und empfangene Bytes der Gemeinschaftskarte seit Spielstart; {@code null} ohne Milo’s Map. */
    private static long[] netzTotal() {
        try {
            Class<?> stats = Class.forName("io.github.josuam.milosmap.share.core.NetStats");
            return (long[]) stats.getMethod("total").invoke(null);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Schieben wie ein Mensch, der etwas sucht: mal kurze, mal lange Züge, schnell und langsam gemischt, dazwischen
     * anhalten und nachsehen. Der Zufall steht unter Samen — jede Karten-Mod bekommt exakt dieselbe Strecke.
     */
    private static void drag(String name, int serie) {
        STEPS.add(mc -> start());
        var zufall = new java.util.Random(5500 + serie);
        double x = 0.5, y = 0.5;
        for (int zug = 0; zug < 9; zug++) {
            double zielX = 0.2 + zufall.nextDouble() * 0.6, zielY = 0.2 + zufall.nextDouble() * 0.6;
            int schritte = 6 + zufall.nextInt(18);
            boolean diagonal = zufall.nextBoolean();
            double sx = x, sy = y;
            then(0, mc -> button(mc, 1));
            for (int i = 1; i <= schritte; i++) {
                // Easing wie eine Hand: langsam anfahren, schnell ziehen, auslaufen.
                double teil = (double) i / schritte, leicht = teil * teil * (3 - 2 * teil);
                double nx = sx + (zielX - sx) * leicht, ny = sy + (diagonal ? (zielY - sy) * leicht : (zielY - sy) * Math.min(1, leicht * 1.4));
                then(0, mc -> move(mc, nx, ny));
                if (zufall.nextInt(9) == 0) then(1 + zufall.nextInt(3), mc -> {}); // kurz innehalten mitten im Zug
            }
            then(0, mc -> button(mc, 0));
            x = zielX; y = zielY;
            then(5 + zufall.nextInt(16), mc -> {}); // stehen bleiben und die Karte lesen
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
        RESULT.addProperty("abgeschlossen", true);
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
        long[] nz = netzTotal();
        netzUp = nz == null ? -1 : nz[0];
        netzDown = nz == null ? -1 : nz[1];
        gc = gcMillis();
        phaseGcCount = gcCount();
        phaseHeap = MEMORY.getHeapMemoryUsage().getUsed();
        phaseDirect = directBytes();
        measuring = true;
    }

    private static void report(Minecraft mc, String name) {
        measuring = false;
        double seconds = (System.nanoTime() - wall) / 1e9;
        long[] sorted = Arrays.copyOf(FRAMES, frames);
        Arrays.sort(sorted);
        double render = (THREADS.getCurrentThreadCpuTime() - cpuRender) / 1e9, all = (OS.getProcessCpuTime() - cpuAll) / 1e9;
        JsonObject phase = new JsonObject();
        phase.addProperty("sekunden", round(seconds));
        phase.addProperty("fps", round(frames / seconds));
        phase.addProperty("bild_ms", round(seconds * 1000 / Math.max(1, frames)));
        phase.addProperty("bild_95_ms", round(at(sorted, 0.95)));
        phase.addProperty("bild_99_ms", round(at(sorted, 0.99)));
        phase.addProperty("bild_max_ms", round(at(sorted, 1)));
        phase.addProperty("spielthread_ms", round(render * 1000 / Math.max(1, frames)));
        phase.addProperty("uebrige_threads_prozent", round((all - render) / seconds * 100));
        phase.addProperty("angelegt_mb_je_s", round((THREADS.getTotalThreadAllocatedBytes() - allocated) / 1048576.0 / seconds));
        long heapNow = MEMORY.getHeapMemoryUsage().getUsed(), directNow = directBytes();
        phase.addProperty("heap_ende_mb", heapNow >> 20);
        phase.addProperty("heap_zuwachs_mb", round((heapNow - phaseHeap) / 1048576.0));
        phase.addProperty("direktpuffer_ende_mb", directNow >> 20);
        phase.addProperty("direktpuffer_zuwachs_mb", round((directNow - phaseDirect) / 1048576.0));
        phase.addProperty("gc_ms", gcMillis() - gc);
        phase.addProperty("gc_anzahl", gcCount() - phaseGcCount);
        if (netzUp >= 0) {
            long[] nzNow = netzTotal();
            if (nzNow != null) {
                phase.addProperty("netz_hoch_kb", round((nzNow[0] - netzUp) / 1000.0));
                phase.addProperty("netz_runter_kb", round((nzNow[1] - netzDown) / 1000.0));
            }
        }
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

    private static long gcCount() {
        return ManagementFactory.getGarbageCollectorMXBeans().stream().mapToLong(GarbageCollectorMXBean::getCollectionCount).sum();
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

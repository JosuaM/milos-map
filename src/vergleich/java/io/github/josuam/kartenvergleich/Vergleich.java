package io.github.josuam.kartenvergleich;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;
import java.io.IOException;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.InactivityFpsLimit;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.AABB;

/**
 * Fährt in einem normalen Spiel (kein Spieltest, volle Bildrate) immer dieselbe Strecke ab und misst. Kennt keine der
 * Karten-Mods, bedient sie nur über ihre Kartentaste und die Maus ({@code -Pmit=milo|xaero|nichts}; Ausnahme: der Höhenregler
 * von Milo’s Map). Jede Phase weist nach, dass in ihr wirklich passiert ist, was ihr Name sagt: Steht ein Nachweis auf
 * „nicht erfüllt“, ist der Lauf in {@code ergebnis.json} als {@code "gueltig": false} markiert und zählt nicht.
 * {@code tools/karte/messen.mjs} (Home) startet die Läufe und wertet aus. Anleitung: Home, {@code docs/insel-minecraft-karte.md}, „Messen“.
 */
public final class Vergleich implements ClientModInitializer {
    private interface Step { void run(Minecraft mc); }

    private static final com.sun.management.ThreadMXBean THREADS = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
    private static final com.sun.management.OperatingSystemMXBean OS = (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
    private static final java.lang.management.MemoryMXBean MEMORY = ManagementFactory.getMemoryMXBean();
    private static final String WITH = System.getProperty("vergleich.mit", "nichts");
    /** Kurzer Durchlauf, der nur prüft, ob alle Nachweise gelingen: Seine Zahlen taugen nicht zum Vergleichen. */
    private static final boolean PROBE = Boolean.getBoolean("vergleich.probe");
    private static final double SCALE = PROBE ? 0.3 : 1;
    private static final ArrayDeque<Step> STEPS = new ArrayDeque<>();
    private static final JsonObject RESULT = new JsonObject(), PHASES = new JsonObject(), LOADS = new JsonObject(), MEMORY_POINTS = new JsonObject();
    private static final JsonArray CHECKS = new JsonArray(), COMMAND_ERRORS = new JsonArray();
    private static volatile boolean valid = true;
    /** Die Taste, auf die beide Karten-Mods gelegt werden: sonst gewinnt im Modpack womöglich eine fremde Mod mit K oder M. */
    private static final int MAP_KEY = InputConstants.KEY_F8;
    private static final long LIMIT_MS = 38 * 60 * 1000L;
    private static long worldAsked;
    /** Raster des Mausrads von der Ausgangsstufe bis nah heran. */
    private static final int NEAR = Integer.getInteger("vergleich.nah", 6);
    private static int wait;
    private static boolean planned, ended;
    /** Der Name des gemessenen Spielers: Befehle gehen an ihn, nie an „@a“, sonst träfen sie auch die Bots. */
    private static String me = "";

    private static final long[] FRAMES = new long[400_000];
    private static int frames;
    private static volatile long lastFrame;
    private static long cpuRender, cpuAll, allocated, gc, wall;
    private static long netzUp = -1, netzDown = -1;
    private static long phaseHeap, phaseDirect, phaseGcCount;
    private static volatile long heapPeak, heapCommittedPeak, nonHeapPeak, directPeak, footprintPeak;
    private static volatile boolean measuring;
    /** Abgebaute Blöcke je Spieler, vom Server gezählt. */
    private static final Map<String, Integer> BROKEN = new ConcurrentHashMap<>();

    @Override
    public void onInitializeClient() {
        boolean milo = FabricLoader.getInstance().isModLoaded("milos_map");
        boolean xaero = FabricLoader.getInstance().isModLoaded("xaerominimap") || FabricLoader.getInstance().isModLoaded("xaeroworldmap");
        if (milo != WITH.equals("milo") || xaero != WITH.equals("xaero")) {
            throw new IllegalStateException("Falsche Mods geladen für „" + WITH + "“: milos_map " + milo + ", Xaero " + xaero);
        }
        ClientTickEvents.END_CLIENT_TICK.register(Vergleich::tick);
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> captureLocate(message));
        PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, entity) -> BROKEN.merge(player.getScoreboardName(), 1, Integer::sum));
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
            check("sparkerne", code == 0, code, "Rückgabe 0");
        } catch (IOException | InterruptedException e) {
            check("sparkerne", false, e.toString(), "taskpolicy vorhanden");
        }
    }

    // ----- Speicher ---------------------------------------------------------------------------------------------------------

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

    /** Der Speicher des Prozesses, wie ihn das Betriebssystem sieht, in MB; {@code -1}, wenn es sich nicht fragen lässt. */
    private static long processMb() {
        long pid = ProcessHandle.current().pid();
        boolean windows = System.getProperty("os.name").startsWith("Windows");
        try {
            Process p = (windows ? new ProcessBuilder("powershell", "-NoProfile", "-Command", "(Get-Process -Id " + pid + ").WorkingSet64")
                    : new ProcessBuilder("ps", "-o", "rss=", "-p", Long.toString(pid))).start();
            String text = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            long value = Long.parseLong(text);
            return windows ? value >> 20 : value >> 10;
        } catch (IOException | NumberFormatException e) {
            return -1;
        }
    }

    /** Die größten Posten im Heap: zeigt, WAS nach dem Aufräumen liegen bleibt, nicht nur wie viel. */
    private static JsonArray histogram() {
        JsonArray rows = new JsonArray();
        try {
            String text = (String) ManagementFactory.getPlatformMBeanServer().invoke(new javax.management.ObjectName("com.sun.management:type=DiagnosticCommand"),
                    "gcClassHistogram", new Object[] {new String[0]}, new String[] {String[].class.getName()});
            text.lines().limit(43).forEach(rows::add);
        } catch (Exception e) {
            rows.add("ging nicht: " + e);
        }
        return rows;
    }

    /** Messpunkt „was bleibt liegen“: zweimal aufräumen, warten, dann Heap und Prozess-Speicher ablesen. Bei allen Fällen an derselben Stelle. */
    private static void memoryPoint(String name, boolean classes) {
        then(40, mc -> { keysOff(mc); System.gc(); });
        then(60, mc -> System.gc());
        then(5, mc -> {
            JsonObject point = new JsonObject();
            point.addProperty("heap_mb", MEMORY.getHeapMemoryUsage().getUsed() >> 20);
            point.addProperty("nonheap_mb", MEMORY.getNonHeapMemoryUsage().getUsed() >> 20);
            point.addProperty("direktpuffer_mb", directBytes() >> 20);
            point.addProperty("prozess_mb", processMb());
            if (classes) point.add("klassen", histogram());
            MEMORY_POINTS.add(name, point);
            write(mc);
        });
    }

    // ----- Rahmen -----------------------------------------------------------------------------------------------------------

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
    }

    private static void tick(Minecraft mc) {
        if (ended) return;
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
            // Kreativ, nicht Zuschauer: Bots erben die Spielart der Welt und könnten als Zuschauer nichts bauen.
            mc.createWorldOpenFlows().createFreshLevel("vergleich",
                    new LevelSettings("vergleich", GameType.CREATIVE, LevelSettings.DifficultySettings.DEFAULT, true, WorldDataConfiguration.DEFAULT),
                    WorldOptions.defaultWithRandomSeed().withSeed(OptionalLong.of(20261227L)), WorldPresets::createNormalWorldDimensions, mc.gui.screen());
            wait = 20;
            return;
        }
        if (mc.player == null || mc.level == null) return;
        if (!RESULT.has("welt_beitreten_ms")) {
            RESULT.addProperty("welt_beitreten_ms", (System.nanoTime() - worldAsked) / 1_000_000);
            me = mc.player.getScoreboardName();
        }
        if ((System.nanoTime() - worldAsked) / 1_000_000 > LIMIT_MS) {
            abort(mc, "Zeitgrenze erreicht");
            return;
        }
        try {
            botTick(mc);
            if (wait-- > 0) return;
            Step step = STEPS.poll();
            if (step != null) step.run(mc);
        } catch (RuntimeException e) {
            e.printStackTrace();
            abort(mc, e.toString());
        }
    }

    /** Ein Abbruch behält alles bisher Gemessene und sagt, woran es lag. */
    private static void abort(Minecraft mc, String why) {
        ended = true;
        RESULT.addProperty("abbruch", why);
        valid = false;
        write(mc);
        mc.stop();
    }

    private static void then(int ticks, Step step) {
        STEPS.add(mc -> { step.run(mc); wait = ticks; });
    }

    private static int ticks(int n) {
        return Math.max(10, (int) (n * SCALE));
    }

    /** Hält den Ablauf an, bis die Bedingung gilt (höchstens {@code seconds}); ob sie je galt, steht als Nachweis da. */
    private static void await(String name, int seconds, java.util.function.Predicate<Minecraft> done) {
        STEPS.add(new Step() {
            private long until;
            @Override
            public void run(Minecraft mc) {
                if (until == 0) until = System.nanoTime() + seconds * 1_000_000_000L;
                boolean ok = done.test(mc);
                if (!ok && System.nanoTime() < until) { STEPS.addFirst(this); return; }
                if (name != null) check(name, ok, ok ? "erreicht" : "nach " + seconds + " s nicht", "erreicht");
            }
        });
    }

    /** Fragt den Server auf seinem eigenen Thread und macht im Ablauf weiter, sobald die Antwort da ist. */
    private static <T> void ask(Function<MinecraftServer, T> question, java.util.function.BiConsumer<Minecraft, T> answer) {
        STEPS.add(new Step() {
            private CompletableFuture<T> future;
            @Override
            public void run(Minecraft mc) {
                if (future == null) {
                    var server = mc.getSingleplayerServer();
                    future = server.submit(() -> question.apply(server));
                }
                if (!future.isDone()) { STEPS.addFirst(this); return; }
                answer.accept(mc, future.join());
            }
        });
    }

    private static synchronized void check(String name, boolean ok, Object found, String wanted) {
        JsonObject c = new JsonObject();
        c.addProperty("name", name);
        c.addProperty("ok", ok);
        c.addProperty("gefunden", String.valueOf(found));
        c.addProperty("soll", wanted);
        CHECKS.add(c);
        if (!ok) valid = false;
        System.out.println("[Vergleich] " + WITH + " | Nachweis " + name + ": " + (ok ? "ok" : "NICHT ERFÜLLT") + " (" + found + ", soll " + wanted + ")");
    }

    /** Ein Befehl als Server, ohne Chat-Meldungen. Scheitert er, steht das im Ergebnis und der Lauf gilt nicht. */
    private static void command(Minecraft mc, String line) {
        var server = mc.getSingleplayerServer();
        server.execute(() -> {
            var ear = new net.minecraft.commands.CommandSource() {
                @Override
                public void sendSystemMessage(net.minecraft.network.chat.Component message) {
                    synchronized (COMMAND_ERRORS) {
                        if (COMMAND_ERRORS.size() < 30) COMMAND_ERRORS.add(line + " → " + message.getString());
                    }
                }

                @Override
                public boolean acceptsSuccess() { return false; }

                @Override
                public boolean acceptsFailure() { return true; }

                @Override
                public boolean shouldInformAdmins() { return false; }
            };
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSource(ear), line);
        });
    }

    // ----- Die Strecke ------------------------------------------------------------------------------------------------------

    private static final int PLATFORM = 12;
    /** Ein Arbeitsplatz neben dem Dorf: eben, damit Bauen, Abbauen und Tiere in jedem Lauf gleich sicher funktionieren. */
    private static int baseX, baseY, baseZ;

    private static void plan() {
        for (String rule : new String[] {"advance_time false", "advance_weather false", "keep_inventory true", "spawn_mobs false",
                "spawn_monsters false", "spawn_wandering_traders false", "spawn_patrols false", "spawn_phantoms false",
                "show_advancement_messages false", "send_command_feedback false", "log_admin_commands false", "fall_damage false"}) {
            then(2, mc -> command(mc, "gamerule " + rule));
        }
        then(5, mc -> command(mc, "time set noon"));
        then(5, mc -> command(mc, "weather clear"));
        // Unverwundbar: Ein Todesfall mitten im Lauf würde die Strecke verstellen, gemessen wird die Last.
        then(5, mc -> command(mc, "effect give " + me + " minecraft:resistance infinite 4 true"));
        then(5, mc -> command(mc, "effect give " + me + " minecraft:saturation infinite 0 true"));
        then(10, Vergleich::connectShare);

        // Ein echtes Dorf suchen (festgelegter Samen: immer dasselbe), dort den Arbeitsplatz anlegen.
        then(10, mc -> { locating = true; mc.player.connection.sendCommand("locate structure minecraft:village_plains"); });
        await("dorf gefunden", 30, mc -> village != null);
        then(100, mc -> { fly(mc, true); command(mc, "tp " + me + " " + dorfX() + " 180 " + dorfZ() + " -90 30"); });
        chunksReady("dorf geladen");
        ask(server -> {
            baseX = dorfX() + 40;
            baseZ = dorfZ() + 40;
            return ground(server.overworld(), baseX, baseZ);
        }, (mc, y) -> baseY = y);
        then(5, mc -> command(mc, "fill " + (baseX - PLATFORM) + " " + (baseY - 1) + " " + (baseZ - PLATFORM) + " " + (baseX + PLATFORM) + " " + (baseY - 1) + " " + (baseZ + PLATFORM) + " minecraft:stone"));
        then(20, mc -> command(mc, "fill " + (baseX - PLATFORM) + " " + baseY + " " + (baseZ - PLATFORM) + " " + (baseX + PLATFORM) + " " + (baseY + 12) + " " + (baseZ + PLATFORM) + " minecraft:air"));
        standAtBase(-90, 20);
        measure("stehen", ticks(200));

        // Viele Tiere und Dorfbewohner auf dem Boden, die sich von selbst bewegen.
        then(40, Vergleich::spawnAnimals);
        measure("dorf mit tieren", ticks(240));
        ask(server -> server.overworld().getEntitiesOfClass(LivingEntity.class, new AABB(baseX - 48, baseY - 20, baseZ - 48, baseX + 48, baseY + 30, baseZ + 48),
                e -> !(e instanceof Player) && e.isAlive()).size(), (mc, n) -> check("tiere leben", n >= ANIMALS * 0.8, n, "mindestens " + (int) (ANIMALS * 0.8)));

        // Die Bots kommen dazu: Ein Haufen baut und gräbt am Arbeitsplatz, Verstreute laden ferne Chunks.
        then(100, Vergleich::spawnBots);
        then(40, Vergleich::activateBots);
        ask(Vergleich::botWork, (mc, work) -> botWorkBefore = work);
        measure("dorf mit bots", ticks(600));
        ask(Vergleich::botWork, Vergleich::checkBots);
        pictureStep("dorf");

        // Bauen und sofort wieder abbauen, mit echter Hand und echtem Blick.
        then(10, mc -> command(mc, "item replace entity " + me + " weapon.mainhand with minecraft:stone 64"));
        standAtBase(0, 45);
        int[] before = new int[2];
        ask(server -> built(server, me), (mc, v) -> { before[0] = v[0]; before[1] = v[1]; });
        measureBehavior("bauen und abbauen", new BuildBreak(), (int) Math.ceil(30 * SCALE) + 2);
        ask(server -> built(server, me), (mc, v) -> {
            check("von Hand gebaut", v[0] - before[0] >= 10, v[0] - before[0], "mindestens 10 Blöcke gesetzt");
            check("von Hand abgebaut", v[1] - before[1] >= 10, v[1] - before[1], "mindestens 10 Blöcke abgebaut");
        });

        // TNT: zwei Wellen fertig gezündet, damit jede sicher und gleich hochgeht.
        tntWave("tnt-explosion", 0);
        tntWave("tnt zweite welle", 1);

        // Bergbau: in Überleben mit der Spitzhacke eine Treppe in die Tiefe.
        standAtBase(90, 62);
        then(10, mc -> {
            fly(mc, false);
            command(mc, "gamemode survival " + me);
            command(mc, "item replace entity " + me + " weapon.mainhand with minecraft:netherite_pickaxe");
            command(mc, "effect give " + me + " minecraft:haste infinite 1 true");
        });
        int[] dug = new int[1];
        then(20, mc -> dug[0] = BROKEN.getOrDefault(me, 0));
        measureBehavior("bergbau von hand", new Mine(), (int) Math.ceil(30 * SCALE) + 2);
        then(5, mc -> {
            int n = BROKEN.getOrDefault(me, 0) - dug[0];
            check("bergbau", n >= 20, n, "mindestens 20 Blöcke abgebaut");
            command(mc, "gamemode creative " + me);
            command(mc, "effect clear " + me + " minecraft:haste");
        });

        // Große Karte aufdecken: schnell und weit fliegen, mit Richtungswechseln, mal höher, mal tiefer.
        then(40, mc -> { fly(mc, true); command(mc, "tp " + me + " " + baseX + " 170 " + baseZ + " -90 0"); command(mc, "attribute " + me + " minecraft:flying_speed base set 0.12"); });
        for (int i = 1; i <= 3; i++) flight("große karte aufdecken " + i, i, ticks(1200), 800 * SCALE);
        then(20, mc -> {});
        measure("nach dem flug stehen", ticks(200));

        // Nether: als Zuschauer, damit keine Wand den Flug aufhält.
        then(20, mc -> { command(mc, "gamemode spectator " + me); command(mc, "execute in minecraft:the_nether run tp " + me + " 0 70 0 -90 10"); });
        await("im nether", 40, mc -> mc.level != null && mc.level.dimension() == Level.NETHER);
        chunksReady(null);
        flight("nether fliegen", 5, ticks(900), 500 * SCALE);
        if (!WITH.equals("nichts")) {
            then(60, mc -> { mc.gui.setScreen(null); key(mc); });
            then(20, mc -> picture(mc, "karte-nether"));
            measure("Karte offen im Nether", ticks(100));
            then(10, mc -> mc.gui.setScreen(null));
        }
        then(20, mc -> { command(mc, "execute in minecraft:overworld run tp " + me + " " + baseX + " " + (baseY + 40) + " " + baseZ + " -90 30"); command(mc, "gamemode creative " + me); });
        await("zurück in der Oberwelt", 40, mc -> mc.level != null && mc.level.dimension() == Level.OVERWORLD);
        chunksReady(null);
        then(20, mc -> botTakt = -1); // Bots ruhen, damit die Karten-Messungen ein ruhiges Bild haben
        then(10, mc -> { for (String n : CLUSTER) command(mc, "player " + n + " stop"); });

        // Bei allen Fällen an derselben Stelle: was liegt nach dem Spielen im Speicher?
        memoryPoint("nach dem spiel", false);

        if (!WITH.equals("nichts")) {
            loadTimes();
            then(20, mc -> { mc.gui.setScreen(null); start(); key(mc); });
            then(60, mc -> {});
            STEPS.add(mc -> report(mc, "Karte öffnen (3 s)"));
            then(40, mc -> picture(mc, "karte"));
            measure("Karte offen", ticks(200));
            drag("Karte schieben", 42);
            zoomBurst("Karte zoomen", 48, 11);
            then(40, mc -> picture(mc, "karte-zoom"));
            // Nah heran, wo unsere Karte räumlich zeichnet.
            for (int i = 0; i < NEAR; i++) then(2, mc -> mc.mouseHandler.onScroll(mc.getWindow().handle(), 0, 1));
            then(60, mc -> {});
            measure("nah stehen", ticks(200));
            drag("nah schieben", 43);
            then(40, mc -> picture(mc, "karte-nah"));
            if (WITH.equals("milo")) cutting();
            then(40, mc -> mc.gui.setScreen(null));
            then(10, mc -> picture(mc, "hud"));
            flight("weiterspielen nach der karte", 4, ticks(600), 300 * SCALE);
            mapCycles();
        } else {
            // Ohne Karte ebenso lange weiterleben, damit der letzte Messpunkt vergleichbar bleibt.
            flight("weiterspielen nach der karte", 4, ticks(600), 300 * SCALE);
            then(PROBE ? 200 : 900, mc -> {});
        }
        memoryPoint("am ende", true);
        then(0, Vergleich::finish);
    }

    private static void finish(Minecraft mc) {
        check("befehle", COMMAND_ERRORS.isEmpty(), COMMAND_ERRORS.size() + " fehlgeschlagen", "keiner schlägt fehl");
        ended = true;
        RESULT.addProperty("abgeschlossen", true);
        write(mc);
        mc.stop();
    }

    private static void standAtBase(int yaw, int pitch) {
        then(40, mc -> { fly(mc, false); command(mc, "tp " + me + " " + (baseX + 0.5) + " " + baseY + " " + (baseZ + 0.5) + " " + yaw + " " + pitch); });
        await(null, 10, mc -> mc.player.onGround());
        then(5, mc -> check("steht am boden", mc.player.onGround() && Math.abs(mc.player.getY() - baseY) < 6, Math.round(mc.player.getY()), "etwa Höhe " + baseY));
    }

    private static void fly(Minecraft mc, boolean on) {
        var a = mc.player.getAbilities();
        if (a.mayfly || !on) {
            a.flying = on;
            mc.player.onUpdateAbilities();
        }
    }

    private static int ground(net.minecraft.server.level.ServerLevel level, int x, int z) {
        level.getChunk(x >> 4, z >> 4);
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
    }

    /** Wartet, bis rund um den Spieler keine Chunks mehr dazukommen (3 s ruhig), höchstens 60 s. */
    private static void chunksReady(String name) {
        int[] last = {-1};
        long[] since = {0};
        await(name, 60, mc -> {
            int n = mc.level.getChunkSource().getLoadedChunksCount();
            if (n != last[0] || n < 50) { last[0] = n; since[0] = System.nanoTime(); }
            return System.nanoTime() - since[0] > 3_000_000_000L;
        });
        then(0, mc -> {});
    }

    // ----- Echte Spielereingaben -------------------------------------------------------------------------------------------

    private interface Behavior { boolean tick(Minecraft mc); }

    /** Misst ein Verhalten über die Uhr statt über Ticks: Takt für Takt handeln, nach {@code seconds} Sekunden Bericht. */
    private static void measureBehavior(String name, Behavior b, int seconds) {
        STEPS.add(mc -> start());
        STEPS.add(new Step() {
            // Erst beim ersten Lauf die Uhr stellen: Die Schritte werden schon beim Planen gebaut, Minuten bevor sie dran sind.
            private long ende;
            @Override
            public void run(Minecraft mc) {
                if (ende == 0) ende = System.nanoTime() + seconds * 1_000_000_000L;
                if (!b.tick(mc) && System.nanoTime() < ende) { STEPS.addFirst(this); return; }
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

    private static void face(Minecraft mc, double yaw, double pitch) {
        mc.player.setYRot((float) yaw);
        mc.player.setXRot((float) pitch);
        mc.player.setYHeadRot((float) yaw);
    }

    /** Fliegen wie mit Elytra: lange Züge, Richtungswechsel, ab und zu höher oder tiefer. Der Weg wird nachgemessen. */
    private static final class Flight implements Behavior {
        private final int ticks;
        private int t;
        private double yaw, distance, lastX, lastZ;
        private final java.util.Random random;
        Flight(int ticks, int series) {
            this.ticks = ticks;
            this.random = new java.util.Random(7300 + series);
            this.yaw = -90 + series * 137;
        }
        @Override
        public boolean tick(Minecraft mc) {
            if (mc.player.getAbilities().mayfly && !mc.player.getAbilities().flying) fly(mc, true);
            if (t > 0) distance += Math.hypot(mc.player.getX() - lastX, mc.player.getZ() - lastZ);
            lastX = mc.player.getX();
            lastZ = mc.player.getZ();
            hold(mc, mc.options.keyUp, true);
            hold(mc, mc.options.keySprint, true);
            if (t % 90 == 70) yaw += 20 + random.nextDouble() * 70;
            if (t % 90 == 0) yaw += random.nextDouble() * 12 - 6;
            // Im Kreativflug ändert nur Springen und Schleichen die Höhe, nicht der Blick.
            hold(mc, mc.options.keyJump, t % 200 < 12 || mc.player.getY() < 120 && mc.level.dimension() == Level.OVERWORLD);
            hold(mc, mc.options.keyShift, t % 200 >= 100 && t % 200 < 112 && mc.player.getY() > 150);
            face(mc, yaw, 20);
            return ++t >= ticks;
        }
    }

    private static void flight(String name, int series, int length, double minimum) {
        Flight f = new Flight(length, series);
        measureBehavior(name, f, length / 20 + 5);
        then(0, mc -> check(name + ": Weg", f.distance >= minimum, Math.round(f.distance) + " Blöcke", "mindestens " + Math.round(minimum)));
    }

    /** Ein gehaltener Angriff wirkt nur mit gefangener Maus: Dafür muss das Spielfenster vorn sein. */
    private static void grabMouse(Minecraft mc) {
        if (!mc.mouseHandler.isMouseGrabbed()) mc.mouseHandler.grabMouse();
    }

    /** Bauen und Abbauen am Arbeitsplatz: setzen, wieder wegschlagen, dabei langsam drehen. */
    private static final class BuildBreak implements Behavior {
        private int t;
        @Override
        public boolean tick(Minecraft mc) {
            grabMouse(mc);
            face(mc, (t / 40) * 30, 45);
            boolean place = (t / 10) % 2 == 0;
            hold(mc, mc.options.keyUse, place);
            hold(mc, mc.options.keyAttack, !place);
            return ++t >= ticks(600);
        }
    }

    /** Von Hand eine Treppe in die Tiefe graben. */
    private static final class Mine implements Behavior {
        private int t;
        private double yaw = 90;
        @Override
        public boolean tick(Minecraft mc) {
            if (t % 120 == 110) yaw += 90;
            grabMouse(mc);
            face(mc, yaw, 62);
            hold(mc, mc.options.keyAttack, true);
            hold(mc, mc.options.keyUp, true);
            return ++t >= ticks(600);
        }
    }

    private static int[] village;
    private static volatile boolean locating;
    private static int dorfX() { return village != null ? village[0] : 1500; }
    private static int dorfZ() { return village != null ? village[1] : 0; }

    private static void captureLocate(net.minecraft.network.chat.Component message) {
        if (!locating) return;
        var m = java.util.regex.Pattern.compile("\\[(-?\\d+), ~, (-?\\d+)\\]").matcher(message.getString());
        if (m.find()) {
            village = new int[] {Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))};
            locating = false;
            RESULT.addProperty("dorf", village[0] + " " + village[1]);
        }
    }

    private static final String[] SPECIES = {"sheep", "sheep", "sheep", "cow", "cow", "cow", "pig", "pig", "chicken", "chicken",
            "villager", "villager", "villager", "villager", "villager", "villager", "horse", "cat", "goat", "rabbit"};
    private static final int ANIMALS = SPECIES.length * 3;

    private static void spawnAnimals(Minecraft mc) {
        for (int i = 0; i < ANIMALS; i++) {
            int dx = (i * 7 % (2 * PLATFORM - 2)) - PLATFORM + 1, dz = (i * 11 % (2 * PLATFORM - 2)) - PLATFORM + 1;
            command(mc, "summon minecraft:" + SPECIES[i % SPECIES.length] + " " + (baseX + dx) + " " + baseY + " " + (baseZ + dz) + " {PersistenceRequired:1b}");
        }
    }

    // ----- Bots (Carpet): weitere Spieler auf dem Server -------------------------------------------------------------------

    private static final String[] CLUSTER = {"Beate", "Bjarne", "Bodo", "Britta", "Bruno", "Bernd", "Bela", "Bente"};
    private static final String[] SCATTER = {"Sven", "Sara", "Sofia", "Simon"};
    private static int botTakt = -1;
    private static final int[][] scatterPos = new int[SCATTER.length][2];
    private static int[] botWorkBefore;

    private static void spawnBots(Minecraft mc) {
        for (int i = 0; i < CLUSTER.length; i++) {
            int x = botX(i), z = botZ(i);
            command(mc, "player " + CLUSTER[i] + " spawn at " + x + " " + baseY + " " + z + " facing " + (i * 45) + " 55 in minecraft:overworld in creative");
        }
        for (int i = 0; i < SCATTER.length; i++) {
            scatterPos[i][0] = baseX + (i % 2 == 0 ? 900 : -900) * (i < 2 ? 1 : 2);
            scatterPos[i][1] = baseZ + (i % 2 == 0 ? -700 : 700);
            command(mc, "player " + SCATTER[i] + " spawn at " + scatterPos[i][0] + " 150 " + scatterPos[i][1] + " facing 0 0 in minecraft:overworld in spectator");
        }
    }

    private static int botX(int i) { return baseX - 9 + (i % 4) * 6; }

    private static int botZ(int i) { return baseZ - 8 + (i / 4) * 16; }

    /** Der Blick auf ein Stück Boden zwei Blöcke weiter, abwechselnd in zwei Richtungen. */
    private static void botLook(Minecraft mc, int i, int turn) {
        int x = botX(i) + (turn % 2 == 0 ? 2 : 0), z = botZ(i) + (turn % 2 == 0 ? 0 : 2);
        command(mc, "player " + CLUSTER[i] + " look at " + (x + 0.5) + " " + (baseY - 0.2) + " " + (z + 0.5));
    }

    private static void activateBots(Minecraft mc) {
        for (int i = 0; i < CLUSTER.length; i++) botLook(mc, i, 0);
        for (String n : CLUSTER) {
            command(mc, "item replace entity " + n + " weapon.mainhand with minecraft:dirt 64");
            command(mc, "player " + n + " use continuous");
        }
        botTakt = 0;
    }

    /** Läuft bei jedem Tick neben der Strecke her: die Bots bleiben in Bewegung, egal welcher Abschnitt gerade misst. */
    private static void botTick(Minecraft mc) {
        if (botTakt < 0) return;
        botTakt++;
        if (botTakt % 40 == 0) {
            int turn = botTakt / 40;
            String n = CLUSTER[turn % CLUSTER.length];
            command(mc, "player " + n + " stop");
            command(mc, "player " + n + ((turn / CLUSTER.length) % 2 == 0 ? " attack continuous" : " use continuous"));
            botLook(mc, turn % CLUSTER.length, turn / CLUSTER.length);
        }
        if (botTakt % 30 == 0) {
            for (int i = 0; i < SCATTER.length; i++) {
                scatterPos[i][0] += (i % 2 == 0 ? 11 : -13);
                scatterPos[i][1] += (i < 2 ? 7 : -9);
                command(mc, "execute in minecraft:overworld run tp " + SCATTER[i] + " " + scatterPos[i][0] + " 150 " + scatterPos[i][1]);
            }
        }
    }

    /** Gesetzt und abgebaut je Spieler. */
    private static int[] built(MinecraftServer server, String name) {
        ServerPlayer p = server.getPlayerList().getPlayerByName(name);
        int placed = p == null ? 0 : p.getStats().getValue(Stats.ITEM_USED.get(Items.DIRT)) + p.getStats().getValue(Stats.ITEM_USED.get(Items.STONE));
        return new int[] {placed, BROKEN.getOrDefault(name, 0)};
    }

    private static int[] botWork(MinecraftServer server) {
        int[] work = new int[CLUSTER.length];
        for (int i = 0; i < work.length; i++) {
            int[] b = built(server, CLUSTER[i]);
            work[i] = b[0] + b[1];
        }
        return work;
    }

    private static void checkBots(Minecraft mc, int[] after) {
        int busy = 0, total = 0;
        for (int i = 0; i < after.length; i++) {
            total += after[i] - botWorkBefore[i];
            if (after[i] > botWorkBefore[i]) busy++;
        }
        check("bots arbeiten", busy >= 6 && total >= 30 * SCALE, busy + " von 8, " + total + " Blöcke", "mindestens 6 Bots und " + Math.round(30 * SCALE) + " Blöcke");
        var server = mc.getSingleplayerServer();
        int present = 0;
        for (String n : CLUSTER) if (server.getPlayerList().getPlayerByName(n) != null) present++;
        for (String n : SCATTER) if (server.getPlayerList().getPlayerByName(n) != null) present++;
        check("bots da", present == 12, present, "12");
    }

    // ----- TNT --------------------------------------------------------------------------------------------------------------

    private static int solidBlocks(net.minecraft.server.level.ServerLevel level, int x, int z, int y) {
        int n = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dx = -6; dx < 46; dx++) for (int dz = -6; dz < 30; dz++) {
            level.getChunk((x + dx) >> 4, (z + dz) >> 4);
            for (int dy = -12; dy < 12; dy++) if (!level.getBlockState(pos.set(x + dx, y + dy, z + dz)).isAir()) n++;
        }
        return n;
    }

    private static void tntWave(String name, int wave) {
        int[] site = new int[3], before = new int[1];
        then(40, mc -> {
            fly(mc, true);
            site[0] = baseX + 40 + wave * 60;
            site[1] = baseZ;
            command(mc, "tp " + me + " " + (site[0] - 20) + " " + (baseY + 30) + " " + (site[1] + 10) + " -90 35");
        });
        chunksReady(null);
        ask(server -> {
            site[2] = ground(server.overworld(), site[0] + 20, site[1] + 12);
            return solidBlocks(server.overworld(), site[0], site[1], site[2]);
        }, (mc, n) -> before[0] = n);
        then(0, mc -> {
            for (int gx = 0; gx < 10; gx++) for (int gz = 0; gz < 6; gz++) {
                command(mc, "summon minecraft:tnt " + (site[0] + gx * 4) + " " + (site[2] + 1) + " " + (site[1] + gz * 4) + " {fuse:" + (20 + (gx + gz) * 4) + "}");
            }
        });
        measure(name, ticks(300));
        then(PROBE ? 100 : 1, mc -> {});
        ask(server -> solidBlocks(server.overworld(), site[0], site[1], site[2]),
                (mc, n) -> check(name + ": Blöcke zerstört", before[0] - n >= 300, before[0] - n, "mindestens 300"));
    }

    private static void pictureStep(String name) {
        then(5, mc -> picture(mc, name));
    }

    // ----- Karte bedienen ---------------------------------------------------------------------------------------------------

    /** Der Zoom wie von Hand: ein Stoß von ein bis drei Rastern, kurze Pause, weiter. */
    private static void zoomBurst(String name, int rasters, int series) {
        STEPS.add(mc -> { move(mc, 0.5, 0.5); start(); });
        var random = new java.util.Random(9100 + series);
        int dir = 1, done = 0;
        while (done < rasters) {
            int burst = 1 + random.nextInt(3);
            for (int k = 0; k < burst && done < rasters; k++, done++) {
                int d = dir;
                then(1, mc -> mc.mouseHandler.onScroll(mc.getWindow().handle(), 0, d));
            }
            if (done >= rasters / 2) dir = -1;
            then(4 + random.nextInt(14), mc -> {});
        }
        STEPS.add(mc -> report(mc, name));
    }

    /** Schieben wie ein Mensch, der etwas sucht. Der Zufall steht unter Samen — jede Karten-Mod bekommt dieselbe Strecke. */
    private static void drag(String name, int series) {
        STEPS.add(mc -> start());
        dragStrokes(series, 9);
        STEPS.add(mc -> report(mc, name));
    }

    private static void dragStrokes(int series, int strokes) {
        var random = new java.util.Random(5500 + series);
        double x = 0.5, y = 0.5;
        for (int stroke = 0; stroke < strokes; stroke++) {
            double toX = 0.2 + random.nextDouble() * 0.6, toY = 0.2 + random.nextDouble() * 0.6;
            int count = 6 + random.nextInt(18);
            double sx = x, sy = y;
            then(0, mc -> { move(mc, sx, sy); button(mc, 1); });
            for (int i = 1; i <= count; i++) {
                // Easing wie eine Hand: langsam anfahren, schnell ziehen, auslaufen.
                double part = (double) i / count, eased = part * part * (3 - 2 * part);
                double nx = sx + (toX - sx) * eased, ny = sy + (toY - sy) * eased;
                then(0, mc -> move(mc, nx, ny));
                if (random.nextInt(9) == 0) then(1 + random.nextInt(3), mc -> {});
            }
            then(0, mc -> button(mc, 0));
            x = toX;
            y = toY;
            then(5 + random.nextInt(16), mc -> {});
        }
    }

    /** Die Karte immer wieder auf und zu: Wächst dabei, was nach dem Aufräumen liegen bleibt, hält etwas Speicher fest. */
    private static void mapCycles() {
        int rounds = PROBE ? 3 : 10;
        for (int block = 1; block <= 3; block++) {
            int b = block;
            STEPS.add(mc -> start());
            for (int i = 0; i < rounds; i++) {
                then(20, mc -> { mc.gui.setScreen(null); key(mc); });
                then(5, mc -> scroll(mc, -1, 3));
                dragStrokes(100 * block + i, 2);
                then(5, mc -> scroll(mc, 1, 3));
                then(10, mc -> mc.gui.setScreen(null));
            }
            STEPS.add(mc -> report(mc, "Karte auf und zu " + b));
            memoryPoint("nach " + block * rounds + " mal auf und zu", block == 3);
        }
    }

    /** Der Höhenregler, gezogen wie von Hand. Xaero hat nichts Vergleichbares. */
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

    // ----- Ladezeiten -------------------------------------------------------------------------------------------------------

    /**
     * Wie lange es dauert, bis die offene Karte fertig ist: vor dem Anstoß ein Bild merken, danach Takt für Takt abgreifen, bis
     * sich 2 Sekunden nichts mehr ändert; es zählt die letzte Änderung. Ändert sich gegenüber vorher gar nichts, hat die Eingabe
     * nicht gewirkt: Dann steht „ohne Wirkung“ da statt einer schmeichelhaften kleinen Zahl. Jede Zeit wird mehrmals gemessen.
     */
    private static void loadTimes() {
        then(0, mc -> mc.gui.setScreen(null));
        then(20, mc -> {});
        settle("Karte erstmals öffnen", Vergleich::key);
        for (int round = 0; round < (PROBE ? 1 : 3); round++) {
            settle("herauszoomen", mc -> scroll(mc, -1, 4));
            settle("wieder heran", mc -> scroll(mc, 1, 4));
            settle("nah heranzoomen", mc -> scroll(mc, 1, NEAR));
            settle("wieder zurück", mc -> scroll(mc, -1, NEAR));
            then(20, mc -> mc.gui.setScreen(null));
            settle("Karte wieder öffnen", Vergleich::key);
        }
        then(10, mc -> mc.gui.setScreen(null));
        then(20, mc -> {});
    }

    private static void settle(String name, Consumer<Minecraft> trigger) {
        STEPS.add(new Step() {
            private int[] before;
            private boolean asked;
            @Override
            public void run(Minecraft mc) {
                if (!asked) { asked = true; grab(mc, pixels -> before = pixels); }
                if (before == null) { STEPS.addFirst(this); return; }
                trigger.accept(mc);
                STEPS.addFirst(new Settle(name, before));
            }
        });
    }

    private static void grab(Minecraft mc, Consumer<int[]> out) {
        RenderTarget target = mc.gameRenderer.mainRenderTarget();
        int divisor = 20;
        while (target.width % divisor != 0 || target.height % divisor != 0) divisor--;
        Screenshot.takeScreenshot(target, divisor, image -> {
            try (image) {
                out.accept(image.getPixels());
            }
        });
    }

    private static final class Settle implements Step {
        private static final long QUIET = 2_000_000_000L, LIMIT = 30_000_000_000L;
        private final String name;
        private final long start = System.nanoTime();
        private long lastChange = start;
        private int[] last;
        private boolean pending, changed;

        Settle(String name, int[] before) {
            this.name = name;
            this.last = before;
        }

        @Override
        public void run(Minecraft mc) {
            long now = System.nanoTime();
            boolean done = now - lastChange > QUIET;
            if (done || now - start > LIMIT) {
                if (!LOADS.has(name)) LOADS.add(name, new JsonArray());
                JsonArray list = LOADS.getAsJsonArray(name);
                if (done && changed) list.add((lastChange - start) / 1_000_000);
                else list.add(JsonNull.INSTANCE);
                System.out.println("[Vergleich] " + WITH + " | Ladezeit " + name + ": " + (!changed ? "ohne Wirkung" : done ? (lastChange - start) / 1_000_000 + " ms" : "nach 30 s noch nicht ruhig"));
                return;
            }
            STEPS.addFirst(this);
            if (pending) return;
            pending = true;
            grab(mc, pixels -> {
                if (differs(pixels, last)) { lastChange = now; changed = true; }
                last = pixels;
                pending = false;
            });
        }

        /** Mehr als 0,3 % deutlich andere Bildpunkte (kleine Marker und der eigene Kopf zählen so nicht). */
        private static boolean differs(int[] a, int[] b) {
            if (a.length != b.length) return true;
            int count = 0;
            for (int i = 0; i < a.length; i++) {
                int d = Math.abs((a[i] & 255) - (b[i] & 255)) + Math.abs((a[i] >> 8 & 255) - (b[i] >> 8 & 255))
                        + Math.abs((a[i] >> 16 & 255) - (b[i] >> 16 & 255));
                if (d > 24) count++;
            }
            return count > a.length * 0.003;
        }
    }

    private static void scroll(Minecraft mc, int direction, int notches) {
        move(mc, 0.5, 0.5);
        for (int i = 0; i < notches; i++) mc.mouseHandler.onScroll(mc.getWindow().handle(), 0, direction);
    }

    // ----- Gemeinschaftskarte (nur Milo’s Map hat sie) ---------------------------------------------------------------------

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
            RESULT.addProperty("server", true);
        } catch (Exception e) {
            check("gemeinschaftskarte verbunden", false, e.toString(), "verbinden möglich");
        }
    }

    /** Gesendete und empfangene Bytes der Gemeinschaftskarte seit Spielstart; {@code null} ohne Milo’s Map. */
    private static long[] netzTotal() {
        try {
            Class<?> stats = Class.forName("io.github.josuam.milosmap.share.core.NetStats");
            return (long[]) stats.getMethod("total").invoke(null);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    // ----- Messen und Schreiben ---------------------------------------------------------------------------------------------

    private static void bindMapKey(Minecraft mc) {
        String wanted = WITH.equals("milo") ? "key.milos_map.open" : "gui.xaero_open_map";
        boolean found = false;
        for (KeyMapping mapping : mc.options.keyMappings) {
            if (mapping.getName().equals(wanted)) {
                mapping.setKey(InputConstants.Type.KEYBOARD.getOrCreate(MAP_KEY));
                found = true;
            }
        }
        KeyMapping.resetMapping();
        if (!WITH.equals("nichts")) check("kartentaste", found, found ? "belegt" : "fehlt", wanted);
        // Chat aus: Meldungen über beitretende Bots würden sonst bei jedem Lauf mitgezeichnet.
        mc.options.chatVisibility().set(net.minecraft.world.entity.player.ChatVisiblity.HIDDEN);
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
        JsonObject memory = new JsonObject();
        memory.addProperty("heap_spitze_mb", heapPeak >> 20);
        memory.addProperty("heap_reserviert_spitze_mb", heapCommittedPeak >> 20);
        memory.addProperty("nonheap_spitze_mb", nonHeapPeak >> 20);
        memory.addProperty("direktpuffer_spitze_mb", directPeak >> 20);
        memory.addProperty("fussabdruck_spitze_mb", footprintPeak >> 20);
        memory.addProperty("threads_spitze", THREADS.getPeakThreadCount());
        memory.addProperty("gc_anzahl", gcCount());
        memory.addProperty("gc_ms", gcMillis());
        RESULT.addProperty("mit", WITH);
        RESULT.addProperty("probe", PROBE);
        RESULT.addProperty("gueltig", valid);
        RESULT.add("nachweise", CHECKS);
        RESULT.add("befehlsfehler", COMMAND_ERRORS);
        RESULT.add("spiel", game);
        RESULT.add("speicher", memory);
        RESULT.add("messpunkte", MEMORY_POINTS);
        RESULT.add("abschnitte", PHASES);
        RESULT.add("ladezeiten_ms", LOADS);
        if (!RESULT.has("abgeschlossen")) RESULT.addProperty("abgeschlossen", false);
        try {
            Files.writeString(mc.gameDirectory.toPath().resolve("ergebnis.json"),
                    new GsonBuilder().setPrettyPrinting().serializeNulls().create().toJson(RESULT), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void measure(String name, int length) {
        then(length, mc -> start());
        STEPS.add(mc -> report(mc, name));
    }

    private static void start() {
        frames = 0;
        lastFrame = System.nanoTime();
        wall = lastFrame;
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
        int over50 = 0, over100 = 0;
        for (long f : sorted) {
            if (f > 50_000_000L) over50++;
            if (f > 100_000_000L) over100++;
        }
        double render = (THREADS.getCurrentThreadCpuTime() - cpuRender) / 1e9, all = (OS.getProcessCpuTime() - cpuAll) / 1e9;
        JsonObject phase = new JsonObject();
        phase.addProperty("sekunden", round(seconds));
        phase.addProperty("bilder", frames);
        phase.addProperty("fps", round(frames / seconds));
        phase.addProperty("bild_95_ms", round(at(sorted, 0.95)));
        phase.addProperty("bild_99_ms", round(at(sorted, 0.99)));
        phase.addProperty("bild_max_ms", round(at(sorted, 1)));
        phase.addProperty("ruckler_ueber_50ms", over50);
        phase.addProperty("ruckler_ueber_100ms", over100);
        phase.addProperty("spielthread_ms", round(render * 1000 / Math.max(1, frames)));
        phase.addProperty("uebrige_threads_prozent", round((all - render) / seconds * 100));
        phase.addProperty("angelegt_mb_je_s", round((THREADS.getTotalThreadAllocatedBytes() - allocated) / 1048576.0 / seconds));
        long heapNow = MEMORY.getHeapMemoryUsage().getUsed(), directNow = directBytes();
        phase.addProperty("heap_ende_mb", heapNow >> 20);
        phase.addProperty("heap_zuwachs_mb", round((heapNow - phaseHeap) / 1048576.0));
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
        System.out.printf("[Vergleich] %s | %s: %.0f FPS, 99%% %.2f / max %.0f ms, Spielthread %.2f ms je Bild%n",
                WITH, name, frames / seconds, at(sorted, 0.99), at(sorted, 1), render * 1000 / Math.max(1, frames));
        write(mc);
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
        String open = mc.gui.screen() == null ? "das Spiel" : mc.gui.screen().getClass().getSimpleName();
        String map = WITH.equals("milo") ? "MapScreen" : WITH.equals("xaero") ? "GuiMap" : null;
        if (map != null && name.startsWith("karte")) check("bild " + name + " zeigt die Karte", open.equals(map), open, map);
        Screenshot.grab(mc.gameDirectory, WITH + "-" + name + ".png", mc.gameRenderer.mainRenderTarget(), 1, text -> {});
    }
}

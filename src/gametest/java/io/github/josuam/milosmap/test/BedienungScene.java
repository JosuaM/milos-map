package io.github.josuam.milosmap.test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import com.sun.net.httpserver.HttpServer;
import io.github.josuam.milosmap.gallery.GalleryScreen;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.mapscreen.MapScreen;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.biome.Biomes;
import io.github.josuam.milosmap.core.ImageRenderer;
import io.github.josuam.milosmap.feature.Requests;
import io.github.josuam.milosmap.search.LastSeen;
import io.github.josuam.milosmap.share.Members;
import io.github.josuam.milosmap.share.ShareClient;
import io.github.josuam.milosmap.share.ShareConfig;
import io.github.josuam.milosmap.share.core.Sender;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import javax.imageio.ImageIO;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/**
 * Die Bedienung des Kartenschirms gegen einen nachgestellten Kartenserver: Spalte rechts, Ebenenwahl, Suche (mit Base und
 * „zuletzt online“), Such-Taste, Post, Tode, Zeichnen, Rausrendern und das Behalten der Einstellungen.
 * Aufruf: {@code ./gradlew runClientGameTest -Pbedienung}.
 */
final class BedienungScene {
    private BedienungScene() {}

    static void run(ClientGameTestContext ctx) {
        Fenster.size(ctx, 1280, 720);
        try (TestSingleplayerContext world = ctx.worldBuilder().create()) {
            var server = world.getServer();
            server.runCommand("execute as @p at @s run fill ~-30 ~-1 ~-30 ~30 ~-1 ~30 minecraft:grass_block");
            server.runCommand("execute as @p at @s run fill ~6 ~-1 ~6 ~20 ~-1 ~16 minecraft:water");
            server.runCommand("execute as @p at @s run fill ~-16 ~ ~-14 ~-8 ~4 ~-8 minecraft:bricks hollow");
            server.runCommand("time set 1000");
            ctx.setScreen(() -> null);
            ctx.runOnClient(mc -> {
                Settings.enabled = true;
                Settings.view = true;
                Settings.save();
                Settings.setOption("drawingShown", null);
            });
            ctx.waitFor(mc -> MilosMapClient.store() != null && MilosMapClient.scannedChunks() > 50, 2400);
            ctx.waitTicks(40);
            int[] pos = ctx.computeOnClient(mc -> new int[] {mc.player.getBlockX(), mc.player.getBlockZ()});
            String me = ctx.computeOnClient(mc -> mc.getUser().getName());
            ctx.runOnClient(mc -> {
                ShareConfig.line = "http://127.0.0.1:9/s26/#test";
                member("welcome", new Sender.Welcome(true, new JsonArray(), null, "besitzer", true, 0));
                member("access", new Members.Access("s26", "test"));
                Requests.useServer(request -> CompletableFuture.completedFuture(ok()));
                objects(me, pos);
                LastSeen.putForTest("alex", List.of(
                        new LastSeen.Player("Alex_Base", "0000000000004000800000000000a1ec", System.currentTimeMillis() - 86_400_000L * 40),
                        new LastSeen.Player("Alexandra", "0000000000004000800000000000a1ed", System.currentTimeMillis() - 86_400_000L)));
            });
            screen(ctx, pos);
            search(ctx, pos);
            mail(ctx);
            deaths(ctx);
            fullViews(ctx);
            webGallery(ctx);
            drawing(ctx);
            render(ctx, pos);
            keeping(ctx);
            deselect(ctx, pos);
            broken(ctx);
            sizes(ctx, pos);
            steady(ctx, pos);
        } finally {
            ctx.runOnClient(mc -> {
                Requests.useServer(null);
                member("welcome", null);
                member("access", null);
                Members.objects().clear();
                ShareConfig.line = "";
                Settings.selection = null;
                Settings.deathsInWorld = true;
                Settings.save();
            });
        }
        System.out.println("[Bedienung] Spalte, Suche, Post, Tode, Zeichnen und Rausrendern gehen");
    }

    private static void screen(ClientGameTestContext ctx, int[] pos) {
        ctx.runOnClient(mc -> MapScreen.lookAt(pos[0], pos[1], 4));
        ctx.setScreen(MapScreen::new);
        ctx.waitTicks(40);
        ctx.takeScreenshot("bedienung-1-karte");
        ctx.runOnClient(mc -> {
            MapScreen screen = (MapScreen) mc.gui.screen();
            for (String id : new String[] {"waypoints", "tasks", "draw", "inbox"}) need(screen.rail(id) != null, "rail button " + id);
            int[] corner = screen.rail("waypoints"), top = screen.rail("inbox");
            need(corner[1] > top[1] && corner[1] < screen.height - 30, "waypoints at the bottom, above the corner");
        });
        cursor(ctx, 16, 16);
        ctx.waitTicks(5);
        ctx.takeScreenshot("bedienung-2-dropdown-maus");
        click(ctx, 16, 16);
        ctx.takeScreenshot("bedienung-3-dropdown-offen");
        click(ctx, 16, 16);
        press(ctx, "more");
        ctx.takeScreenshot("bedienung-4-mehr");
        press(ctx, "rail_settings");
        ctx.takeScreenshot("bedienung-5-einstellungen");
        ctx.setScreen(() -> null);
    }

    private static void search(ClientGameTestContext ctx, int[] pos) {
        // Die Such-Taste ist von Haus aus frei: hier belegt. Sie öffnet die Suche ohne Karte und landet selbst nicht im Feld.
        ctx.runOnClient(mc -> {
            for (var mapping : mc.options.keyMappings) {
                if (mapping.getName().equals("key.milos_map.search")) mapping.setKey(InputConstants.getKey("key.keyboard.j"));
            }
            net.minecraft.client.KeyMapping.resetMapping();
        });
        ctx.getInput().pressKey(InputConstants.KEY_J);
        ctx.waitFor(mc -> mc.gui.screen() instanceof io.github.josuam.milosmap.search.SearchScreen, 100);
        ctx.takeScreenshot("bedienung-suche-ohne-karte");
        ctx.setScreen(() -> new MapScreen("search"));
        ctx.waitFor(mc -> mc.gui.screen() instanceof MapScreen, 100);
        ctx.waitTicks(5);
        ctx.getInput().typeChars("alex");
        ctx.waitTicks(30);
        String query = ctx.computeOnClient(mc -> ((MapScreen) mc.gui.screen()).search().query());
        need(query.equals("alex"), "typed into the search field: " + query);
        int players = ctx.computeOnClient(mc -> ((MapScreen) mc.gui.screen()).search().players().size());
        need(players >= 2, "players found: " + players);
        String seen = ctx.computeOnClient(mc -> {
            var search = ((MapScreen) mc.gui.screen()).search();
            return search.players().stream().map(io.github.josuam.milosmap.search.MapSearch::seen).reduce("", (a, b) -> a + "|" + b);
        });
        need(seen.contains("zuletzt") || seen.contains("seen"), "last seen is shown: " + seen);
        ctx.takeScreenshot("bedienung-6-suche");
        // Genau der Name: die Kamera springt zur Base aus dem Set S26.
        ctx.runOnClient(mc -> MapScreen.lookAt(pos[0] - 500, pos[1] - 500, 4));
        ctx.getInput().typeChars("_base");
        ctx.waitTicks(30);
        double[] center = ctx.computeOnClient(mc -> MapScreen.center());
        need(Math.abs(center[0] - (pos[0] - 12)) < 1 && Math.abs(center[1] - (pos[1] - 11)) < 1, "jumped to the base: " + center[0] + " " + center[1]);
        ctx.takeScreenshot("bedienung-7-base");
        ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
        ctx.waitTicks(3);
        need(ctx.computeOnClient(mc -> ((MapScreen) mc.gui.screen()).search().query().isEmpty()), "Esc clears the search");
        // Biome findet dieselbe Suche.
        ctx.runOnClient(mc -> {
            String[] desert = new String[16];
            java.util.Arrays.fill(desert, "minecraft:desert");
            Biomes.record("overworld", (pos[0] >> 4) + 3, pos[1] >> 4, desert);
            MapScreen.lookAt(pos[0], pos[1], 4);
        });
        click(ctx, 60, ctx.computeOnClient(mc -> mc.getWindow().getGuiScaledHeight()) - 16);
        ctx.getInput().typeChars("desert");
        ctx.waitTicks(40);
        need(ctx.computeOnClient(mc -> !((MapScreen) mc.gui.screen()).search().biomes().isEmpty()), "the search finds biomes");
        ctx.takeScreenshot("bedienung-7b-biom");
        press(ctx, "biome0");
        double[] desert = ctx.computeOnClient(mc -> MapScreen.center());
        need(desert[0] >= ((pos[0] >> 4) + 3) * 16, "jumped to the desert: " + desert[0]);
        ctx.getInput().pressKey(InputConstants.KEY_ESCAPE); // die offene Liste läge sonst über den nächsten Klicks
        ctx.waitTicks(3);
        ctx.setScreen(() -> null);
    }

    private static void mail(ClientGameTestContext ctx) {
        ctx.setScreen(() -> new MapScreen("inbox"));
        ctx.waitTicks(20);
        press(ctx, "mail_post1");
        ctx.takeScreenshot("bedienung-8-post");
        press(ctx, "mail_reply");
        ctx.takeScreenshot("bedienung-9-post-schreiben");
        ctx.setScreen(() -> null);
    }

    /** Die Vollansichten: Einstellungen (mit Suche), Verwaltung, Verbinden, Post „Alle“ und die Laufzeit eines geteilten Sets. */
    private static void fullViews(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            ShareClient.rightsForTest = "besitzer";
            ShareClient.manageForTest = command -> {
                JsonObject answer = ok();
                for (String list : new String[] {"mitglieder", "helfer", "sperren", "gebiete"}) answer.add(list, new JsonArray());
                // Wie die echte Antwort erst später, nicht noch während der Reiter gebaut wird.
                return CompletableFuture.supplyAsync(() -> answer, CompletableFuture.delayedExecutor(50, java.util.concurrent.TimeUnit.MILLISECONDS));
            };
        });
        for (String tab : new String[] {"settings", "admin"}) {
            ctx.setScreen(() -> new MapScreen(tab));
            ctx.waitTicks(20);
            ctx.takeScreenshot("bedienung-20-" + tab);
            if (tab.equals("admin")) {
                for (String section : new String[] {"players", "areas", "worlds", "access"}) {
                    press(ctx, "admin_" + section);
                    ctx.takeScreenshot("bedienung-20-admin-" + section);
                }
                press(ctx, "admin_overview");
            }
            ctx.setScreen(() -> null);
        }
        ctx.runOnClient(mc -> {
            ShareClient.rightsForTest = null;
            ShareClient.manageForTest = null;
        });
        ctx.setScreen(() -> new io.github.josuam.milosmap.share.ShareScreen());
        ctx.waitTicks(15);
        ctx.takeScreenshot("bedienung-21-verbinden");
        ctx.setScreen(() -> new MapScreen("inbox"));
        ctx.waitTicks(15);
        press(ctx, "mail_all");
        ctx.takeScreenshot("bedienung-22-post-alle");
        ctx.setScreen(() -> new MapScreen("waypoints"));
        ctx.waitTicks(15);
        press(ctx, "wp_set_S26");
        ctx.takeScreenshot("bedienung-23-set-laufzeit");
        press(ctx, "wp_lifetime_s26set");
        ctx.setScreen(() -> null);
    }

    /** Die Galerie lädt die Projekte einer (hier nachgestellten) Webseite. */
    private static void webGallery(ClientGameTestContext ctx) {
        HttpServer server;
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            BufferedImage image = new BufferedImage(320, 200, BufferedImage.TYPE_INT_RGB);
            Graphics2D paint = image.createGraphics();
            paint.setColor(new Color(0x3A7A4A));
            paint.fillRect(0, 0, 320, 200);
            paint.setColor(Color.ORANGE);
            paint.fillRect(60, 60, 200, 80);
            paint.dispose();
            ByteArrayOutputStream png = new ByteArrayOutputStream();
            ImageIO.write(image, "png", png);
            server.createContext("/", exchange -> {
                String path = exchange.getRequestURI().getPath();
                byte[] body = path.endsWith("galerie.html") ? "<script>const ALBEN = [[\"test\", \"2026\"]];</script>".getBytes(StandardCharsets.UTF_8)
                        : path.endsWith("test.html") ? ("<div class=\"top-text\"><h1>Testprojekt</h1><p>Drei Bilder.</p></div>"
                                + "<script src=\"g.js\" data-bilder=\"../bilder/b\" data-anzahl=\"3\"></script>").getBytes(StandardCharsets.UTF_8)
                        : png.toByteArray();
                exchange.sendResponseHeaders(200, body.length);
                try (var out = exchange.getResponseBody()) {
                    out.write(body);
                }
            });
            server.start();
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        try {
            GalleryScreen.sourceForTest = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/seiten/galerie.html");
            ctx.setScreen(() -> new GalleryScreen(null));
            ctx.waitTicks(10);
            ctx.runOnClient(mc -> ((GalleryScreen) mc.gui.screen()).showWeb(true));
            ctx.waitTicks(40);
            ctx.takeScreenshot("bedienung-24-galerie-webseite");
            ctx.runOnClient(mc -> ((GalleryScreen) mc.gui.screen()).press(0));
            ctx.waitTicks(40);
            ctx.takeScreenshot("bedienung-25-galerie-projekt");
            ctx.setScreen(() -> null);
        } finally {
            GalleryScreen.sourceForTest = null;
            server.stop(0);
        }
    }

    private static void deaths(ClientGameTestContext ctx) {
        ctx.setScreen(() -> new MapScreen("deaths"));
        ctx.waitTicks(20);
        ctx.takeScreenshot("bedienung-10-tode");
        press(ctx, "deaths_world");
        need(!Settings.deathsInWorld, "deaths in the world switched off");
        ctx.runOnClient(mc -> Settings.load());
        need(!Settings.deathsInWorld, "the switch is saved");
        press(ctx, "deaths_world");
        ctx.setScreen(() -> null);
    }

    private static void drawing(ClientGameTestContext ctx) {
        ctx.setScreen(MapScreen::new);
        ctx.waitTicks(10);
        need(!"on".equals(Settings.option("drawingShown", "off")), "drawing is hidden at first");
        int[] at = ctx.computeOnClient(mc -> ((MapScreen) mc.gui.screen()).rail("draw"));
        click(ctx, at[0] + 10, at[1] + 10);
        click(ctx, at[0] - 5 * 22 + 10, at[1] + 10);
        cursor(ctx, at[0] - 3 * 22, at[1] + 10);
        ctx.waitTicks(5);
        ctx.takeScreenshot("bedienung-11-zeichnen");
        click(ctx, at[0] + 10, at[1] + 10);
        ctx.setScreen(() -> null);
    }

    private static void render(ClientGameTestContext ctx, int[] pos) {
        ctx.runOnClient(mc -> MapScreen.lookAt(pos[0], pos[1], 4));
        ctx.setScreen(MapScreen::new);
        ctx.waitTicks(10);
        double scale = ctx.computeOnClient(mc -> (double) mc.getWindow().getGuiScale());
        int width = ctx.computeOnClient(mc -> mc.getWindow().getGuiScaledWidth()), height = ctx.computeOnClient(mc -> mc.getWindow().getGuiScaledHeight());
        ctx.getInput().setCursorPos((width / 2.0 - 60) * scale, (height / 2.0 - 40) * scale);
        ctx.waitTicks(2);
        ctx.getInput().holdMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        ctx.waitTicks(2);
        ctx.getInput().setCursorPos((width / 2.0 + 60) * scale, (height / 2.0 + 40) * scale);
        ctx.waitTicks(3);
        ctx.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        ctx.waitTicks(5);
        List<String> menu = ctx.computeOnClient(mc -> ((MapScreen) mc.gui.screen()).menu());
        need(menu.contains("render"), "render in the menu of the selection: " + menu);
        ctx.takeScreenshot("bedienung-12-auswahl-menue");
        press(ctx, "render");
        ctx.takeScreenshot("bedienung-13-rausrendern");
        ctx.setScreen(() -> null);
        measure(ctx, pos);
    }

    /** Wie schnell dieser Rechner rendert: einmal wirklich gemessen, steht im Log. */
    private static void measure(ClientGameTestContext ctx, int[] pos) {
        ImageRenderer.Request request = new ImageRenderer.Request(pos[0] - 48, pos[1] - 48, pos[0] + 47, pos[1] + 47, 64, 40, 100, true);
        long pixels = request.pixelWidth() * request.pixelHeight();
        Path target = ctx.computeOnClient(mc -> MilosMapClient.store().root().resolve("messung.png"));
        double seconds = ctx.computeOnClient(mc -> {
            try {
                MilosMapClient.store().saveAll();
                long from = System.nanoTime();
                ImageRenderer.render(MilosMapClient.store(), MilosMapClient.viewedLayer(), request, target, new ImageRenderer.Progress() {
                    @Override public void report(double fraction) {}
                    @Override public boolean cancelled() { return false; }
                });
                return (System.nanoTime() - from) / 1e9;
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        });
        System.out.println("[Bedienung] Messung: " + pixels + " Bildpunkte in " + seconds + " s = " + Math.round(pixels / seconds) + " je Sekunde");
    }

    /** Eine Auswahl geht mit einem Klick daneben, mit Esc und mit dem Knopf an ihrer Ecke wieder weg. */
    private static void deselect(ClientGameTestContext ctx, int[] pos) {
        int[] area = {pos[0] - 5, pos[1] - 5, pos[0] + 5, pos[1] + 5};
        ctx.runOnClient(mc -> MapScreen.lookAt(pos[0], pos[1], 4));
        ctx.setScreen(MapScreen::new);
        ctx.waitTicks(10);
        int width = ctx.computeOnClient(mc -> mc.getWindow().getGuiScaledWidth()), height = ctx.computeOnClient(mc -> mc.getWindow().getGuiScaledHeight());
        Settings.selection = area.clone();
        ctx.waitTicks(3);
        ctx.takeScreenshot("bedienung-14-auswahl-knopf");
        click(ctx, width / 2.0, height / 2.0);
        need(Settings.selection != null, "a click inside keeps the selection");
        click(ctx, width / 2.0 - 90, height / 2.0 + 40);
        need(Settings.selection == null, "a click beside clears the selection");
        Settings.selection = area.clone();
        ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
        ctx.waitTicks(3);
        need(Settings.selection == null && ctx.computeOnClient(mc -> mc.gui.screen() instanceof MapScreen), "Esc clears and keeps the map open");
        Settings.selection = area.clone();
        ctx.waitTicks(3);
        // Der Knopf rechts über der Ecke (22 Punkte Auswahlhälfte bei Zoom 4).
        click(ctx, width / 2.0 + 24 + 2 + 7, height / 2.0 - 20 - 2 - 7);
        need(Settings.selection == null, "the button clears the selection");
        ctx.setScreen(() -> null);
    }

    /** Geht die Karte mitten im Strich zu, wird er beim Server trotzdem geschlossen und bleibt dort nicht offen stehen. */
    private static void broken(ClientGameTestContext ctx) {
        List<String> sent = new CopyOnWriteArrayList<>();
        ctx.runOnClient(mc -> Requests.useServer(request -> {
            sent.add(request.toString());
            JsonObject answer = ok(), object = new JsonObject();
            object.addProperty("id", "strich");
            object.addProperty("rev", 1);
            object.addProperty("typ", "drawing");
            object.add("daten", request.get("daten"));
            answer.add("objekt", object);
            answer.addProperty("rev", 1);
            return CompletableFuture.completedFuture(answer);
        }));
        ctx.setScreen(MapScreen::new);
        ctx.waitTicks(10);
        int[] at = ctx.computeOnClient(mc -> ((MapScreen) mc.gui.screen()).rail("draw"));
        click(ctx, at[0] + 10, at[1] + 10);
        click(ctx, at[0] - 22 + 10, at[1] + 10);
        cursor(ctx, 180, 90);
        ctx.getInput().holdMouse(InputConstants.MOUSE_BUTTON_LEFT);
        for (int i = 1; i <= 12; i++) {
            cursor(ctx, 180 + i * 6, 90 + i * 3);
            ctx.waitTicks(2);
        }
        need(sent.stream().anyMatch(s -> s.contains("offen")), "the stroke grows while drawing: " + sent);
        ctx.setScreen(() -> null);
        ctx.waitTicks(10);
        ctx.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
        need(sent.stream().anyMatch(s -> s.contains("\"fertig\":true")), "the stroke is closed with the map: " + sent);
        ctx.runOnClient(mc -> Requests.useServer(request -> CompletableFuture.completedFuture(ok())));
    }

    /** Jedes Fenster bei der kleinsten und der größten Oberfläche; nichts Anklickbares ragt aus dem Bild. */
    private static void sizes(ClientGameTestContext ctx, int[] pos) {
        for (int[] size : new int[][] {{1280, 960, 4}, {1280, 720, 1}}) {
            Fenster.size(ctx, size[0], size[1]);
            ctx.runOnClient(mc -> {
                mc.options.guiScale().set(size[2]);
                mc.resizeGui();
                MapScreen.lookAt(pos[0], pos[1], 4);
            });
            ctx.setScreen(MapScreen::new);
            ctx.waitTicks(20);
            String name = "bedienung-17-gui" + size[2] + "-";
            ctx.runOnClient(mc -> {
                MapScreen screen = (MapScreen) mc.gui.screen();
                for (String id : new String[] {"waypoints", "tasks", "draw", "inbox", "admin"}) {
                    int[] at = screen.rail(id);
                    need(at == null || at[1] > 26 && at[0] + 20 <= screen.width, "rail button inside the picture: " + id);
                }
            });
            for (String tab : ctx.computeOnClient(mc -> ((MapScreen) mc.gui.screen()).tabs())) {
                ctx.runOnClient(mc -> ((MapScreen) mc.gui.screen()).open(tab));
                ctx.waitTicks(4);
                ctx.takeScreenshot(name + tab);
            }
            ctx.runOnClient(mc -> ((MapScreen) mc.gui.screen()).open("search"));
            ctx.waitTicks(2);
            ctx.getInput().typeChars("a");
            ctx.waitTicks(15);
            ctx.takeScreenshot(name + "suche");
            need(!ctx.computeOnClient(mc -> ((MapScreen) mc.gui.screen()).search().contains(20, 16)), "the hits leave the layer choice free");
            ctx.runOnClient(mc -> ((MapScreen) mc.gui.screen()).search().clear());
            ctx.setScreen(() -> null);
        }
        Fenster.size(ctx, 1280, 720);
    }

    /**
     * Schieben um wenige Bildschirmpunkte verschiebt das ganze Kartenbild um genau so viele: Kacheln, Schatten, Marker und
     * Auswahl bleiben zueinander stehen. Geprüft bei zwei Oberflächengrößen und drei Zoomstufen.
     */
    private static void steady(ClientGameTestContext ctx, int[] pos) {
        Settings.selection = new int[] {pos[0] - 10, pos[1] - 9, pos[0] + 3, pos[1] + 2};
        for (int gui : new int[] {3, 2}) {
            ctx.runOnClient(mc -> {
                mc.options.guiScale().set(gui);
                mc.resizeGui();
            });
            // Was wirklich gilt: In einem kleineren Fenster nimmt das Spiel die verlangte Größe nicht an.
            double scale = ctx.computeOnClient(mc -> (double) mc.getWindow().getGuiScale());
            for (double zoom : new double[] {0.71, 2.317, 9.137}) {
                double step = 1 / (zoom * scale);
                double x = pos[0] + 0.13, z = pos[1] + 0.41;
                ctx.runOnClient(mc -> MapScreen.lookAt(x, z, zoom));
                ctx.setScreen(MapScreen::new);
                cursor(ctx, 2, 100);
                ctx.waitTicks(80);
                BufferedImage first = settled(ctx, "bedienung-15-ruhig-" + gui + "-" + zoom);
                for (int k : new int[] {1, 2, 5}) {
                    ctx.runOnClient(mc -> MapScreen.lookAt(x + k * step, z + k * step, zoom));
                    ctx.waitTicks(20);
                    BufferedImage moved = settled(ctx, "bedienung-16-versetzt-" + gui + "-" + zoom + "-" + k);
                    int different = different(moved, first, k);
                    System.out.println("[Bedienung] Versatz " + k + ", GUI " + scale + ", Zoom " + zoom + ": " + different + " Bildpunkte anders");
                    // Die Grenzen gelten für ein Bild von 1280 × 720; der verglichene Ausschnitt wächst mit dem Bild.
                    double area = first.getWidth() * (double) first.getHeight() / (1280 * 720);
                    need(different < (zoom * scale >= 12 ? 4000 * k : 200) * Math.max(1, area), "the picture changes while panning: " // räumlich wandern die Seitenflächen mit
                            + "" + different + " pixels, gui " + scale + " zoom " + zoom + " by " + k);
                }
                ctx.setScreen(() -> null);
            }
        }
        ctx.runOnClient(mc -> {
            mc.options.guiScale().set(0);
            mc.resizeGui();
        });
    }

    /** Wie viele Bildpunkte der Mitte (ohne Spalte, Leisten und Ränder) nicht einfach um {@code k} gewandert sind. */
    private static int different(BufferedImage moved, BufferedImage first, int k) {
        int different = 0, wide = Math.min(moved.getWidth(), first.getWidth() - k), high = Math.min(moved.getHeight(), first.getHeight() - k);
        for (int py = high * 18 / 100; py < high * 78 / 100; py++) for (int px = wide * 20 / 100; px < wide * 78 / 100; px++) {
            if (moved.getRGB(px, py) != first.getRGB(px + k, py + k)) different++;
        }
        return different;
    }

    /** Ein Bild, sobald sich nichts mehr tut: Auf langsamen Rechnern laden die Kacheln noch nach. */
    private static BufferedImage settled(ClientGameTestContext ctx, String name) {
        BufferedImage last = picture(ctx, name);
        for (int i = 0; i < 20; i++) {
            ctx.waitTicks(10);
            BufferedImage next = picture(ctx, name);
            if (next.getWidth() == last.getWidth() && different(next, last, 0) == 0) return next;
            last = next;
        }
        return last;
    }

    private static BufferedImage picture(ClientGameTestContext ctx, String name) {
        try {
            return ImageIO.read(ctx.takeScreenshot(name).toFile());
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    /** Zoom, Zeichenfarbe und Auswahl stehen auch nach dem Neuladen der Einstellungen. */
    private static void keeping(ClientGameTestContext ctx) {
        String zoom = Settings.option("map.zoom", "");
        String colour = Settings.option("drawingColor", "");
        ctx.runOnClient(mc -> Settings.load());
        need(!zoom.isEmpty() && zoom.equals(Settings.option("map.zoom", "")), "zoom is saved: " + zoom);
        need(colour.equals(Settings.option("drawingColor", "")), "drawing colour is saved");
    }

    private static void objects(String me, int[] pos) {
        long now = System.currentTimeMillis();
        JsonObject set = new JsonObject();
        set.addProperty("name", "S26");
        object("waypoint_set", "s26set", set, "oeffentlich", null);
        JsonObject point = new JsonObject(), sides = new JsonObject(), side = new JsonObject();
        side.addProperty("x", pos[0] - 12);
        side.addProperty("y", 64);
        side.addProperty("z", pos[1] - 11);
        sides.add("overworld", side);
        point.addProperty("set", "s26set");
        point.addProperty("titel", "Alex_Base");
        point.add("positionen", sides);
        object("waypoint", "base", point, "oeffentlich", null);
        String mine = ctxId(me);
        mail("post1", "Alexandra", "0000000000004000800000000000a1ed", mine, me,
                "Hallo! Treffen wir uns heute Abend am Bahnhof? Ich bringe Schienen und zwei Stapel Eichenholz mit, du die Fackeln.", now - 3_600_000);
        mail("post2", "Alex_Base", "0000000000004000800000000000a1ec", mine, me, "Deine Kiste am Hafen ist voll.", now - 90_000_000);
        mail("post3", "Steve", "0000000000004000800000000000a1ee", mine, me, "Kommst du am Samstag zum Event?", now - 200_000_000);
        for (String[] dead : new String[][] {{"d1", "Alexandra", "0000000000004000800000000000a1ed", "120"}, {"d2", "Steve", "0000000000004000800000000000a1ee", "3000"}}) {
            JsonObject data = new JsonObject(), player = new JsonObject();
            player.addProperty("id", dead[2]);
            player.addProperty("name", dead[1]);
            data.add("spieler", player);
            data.addProperty("x", pos[0] + 14);
            data.addProperty("y", 63);
            data.addProperty("z", pos[1] - (dead[0].equals("d1") ? 5 : 18));
            object("death", dead[0], data, null, Instant.ofEpochMilli(now - Long.parseLong(dead[3]) * 60_000).toString());
        }
    }

    private static String ctxId(String name) {
        return io.github.josuam.milosmap.inbox.Mail.key(net.minecraft.client.Minecraft.getInstance().getUser().getProfileId().toString());
    }

    private static void mail(String id, String from, String fromId, String toId, String to, String text, long at) {
        JsonObject data = new JsonObject(), sender = new JsonObject(), receiver = new JsonObject();
        sender.addProperty("id", fromId);
        sender.addProperty("name", from);
        receiver.addProperty("id", toId);
        receiver.addProperty("name", to);
        data.add("sender", sender);
        data.add("empfaenger", receiver);
        data.addProperty("text", text);
        object("inbox", id, data, null, Instant.ofEpochMilli(at).toString());
    }

    private static void object(String type, String id, JsonObject data, String visibility, String created) {
        JsonObject object = new JsonObject();
        object.addProperty("id", id);
        object.addProperty("typ", type);
        object.addProperty("rev", 1);
        if (type.equals("death")) object.addProperty("dimension", "overworld");
        if (visibility != null) object.addProperty("sichtbarkeit", visibility);
        if (created != null) object.addProperty("erstelltAm", created);
        object.add("daten", data);
        Requests.keep(object);
    }

    private static JsonObject ok() {
        JsonObject answer = new JsonObject();
        answer.addProperty("ok", true);
        return answer;
    }

    private static void member(String name, Object value) {
        try {
            var field = Members.class.getDeclaredField(name);
            field.setAccessible(true);
            field.set(null, value);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void press(ClientGameTestContext ctx, String id) {
        ctx.runOnClient(mc -> need(((MapScreen) mc.gui.screen()).press(id, 0.5), "nothing to press: " + id));
        ctx.waitTicks(8);
    }

    private static void cursor(ClientGameTestContext ctx, double x, double y) {
        double scale = ctx.computeOnClient(mc -> (double) mc.getWindow().getGuiScale());
        ctx.getInput().setCursorPos(x * scale, y * scale);
        ctx.waitTick();
    }

    private static void click(ClientGameTestContext ctx, double x, double y) {
        cursor(ctx, x, y);
        ctx.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        ctx.waitTicks(5);
    }

    private static void need(boolean right, String what) {
        if (!right) throw new AssertionError("Bedienung scene: " + what);
    }
}

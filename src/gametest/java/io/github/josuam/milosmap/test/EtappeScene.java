package io.github.josuam.milosmap.test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import io.github.josuam.milosmap.gallery.GalleryScreen;
import io.github.josuam.milosmap.mapscreen.MapScreen;
import io.github.josuam.milosmap.MilosMapClient;
import io.github.josuam.milosmap.gallery.PictureViewScreen;
import io.github.josuam.milosmap.Settings;
import io.github.josuam.milosmap.drawing.LocalStrokes;
import io.github.josuam.milosmap.feature.Features;
import io.github.josuam.milosmap.feature.Requests;
import io.github.josuam.milosmap.photos.PhotoFeature;
import io.github.josuam.milosmap.share.Members;
import io.github.josuam.milosmap.share.core.Sender;
import io.github.josuam.milosmap.waypoints.InfoBoard;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import javax.imageio.ImageIO;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.resources.language.I18n;

/**
 * Ohne Verbindung zeichnen, Entwürfe und eigene Fotos; danach mit einem gespielten Kartenserver die neuen Oberflächen:
 * Aufgabenfelder, Gruppen, Infotafel, Mitgliederliste und Fotoanfragen. Aufruf: {@code ./gradlew runClientGameTest -Petappen}.
 */
final class EtappeScene {
    private EtappeScene() {}

    static void run(ClientGameTestContext ctx) {
        Fenster.size(ctx, 1280, 720);
        try (TestSingleplayerContext world = ctx.worldBuilder().create()) {
            var server = world.getServer();
            server.runCommand("gamemode creative @a");
            server.runCommand("execute as @p at @s run fill ~-40 ~-1 ~-30 ~40 ~-1 ~30 minecraft:grass_block");
            ctx.setScreen(() -> null);
            ctx.runOnClient(mc -> {
                Settings.enabled = true;
                Settings.view = true;
                Settings.mini = false;
                Settings.save();
                Settings.setOption("photos", null);
                Settings.setOption("drawingBoard", null);
                Settings.setOption("tasksPinned", null);
            });
            ctx.waitFor(mc -> MilosMapClient.store() != null && MilosMapClient.scannedChunks() >= 20, 2400);
            int[] pos = ctx.computeOnClient(mc -> new int[] {mc.player.getBlockX(), mc.player.getBlockZ()});
            ctx.runOnClient(mc -> MapScreen.lookAt(pos[0], pos[1], 4));
            drawingOffline(ctx);
            drafts(ctx);
            photo(ctx, server);
            try {
                connected(ctx, pos);
            } finally {
                ctx.runOnClient(mc -> {
                    Requests.useServer(null);
                    access(null);
                    Members.welcomeForTest(null);
                    Settings.setOption("drawingBoard", null);
                });
                ctx.setScreen(() -> null);
            }
        }
        System.out.println("[Etappen] Zeichnen ohne Verbindung, Entwürfe, Fotos, Aufgabenfelder, Gruppen und Infotafel gehen");
    }

    private static void drawingOffline(ClientGameTestContext ctx) {
        ctx.setScreen(MapScreen::new);
        ctx.waitTicks(20);
        tool(ctx, 0);
        stroke(ctx, 90);
        tool(ctx, 7);
        stroke(ctx, 130);
        ctx.takeScreenshot("etappe-1-zeichnen-ohne-verbindung");
        ctx.setScreen(() -> null);
        int saved = ctx.computeOnClient(mc -> new LocalStrokes(MilosMapClient.store().root().resolve(LocalStrokes.FILE)).all().size());
        need(saved == 2, "local strokes: " + saved);
    }

    private static void drafts(ClientGameTestContext ctx) {
        for (int round = 0; round < 2; round++) {
            ctx.setScreen(MapScreen::new);
            ctx.waitTicks(20);
            double[] size = size(ctx);
            cursor(ctx, size[0] / 2 - 60, size[1] / 2 - 30);
            ctx.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
            ctx.waitTicks(5);
            press(ctx, "wp_here");
            boolean first = round == 0;
            ctx.runOnClient(mc -> {
                EditBox box = mc.gui.screen().children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                        .filter(b -> b.getMessage().getString().equals(I18n.get("milosmap_waypoints.name"))).findFirst()
                        .orElseThrow(() -> new AssertionError("No name field"));
                if (first) box.setValue("Halb getippt");
                else {
                    // X hat den Entwurf verworfen.
                    need(!box.getValue().equals("Halb getippt"), "closing with X must discard the draft");
                    box.setValue("Fertig getippt");
                }
            });
            ctx.waitTicks(5);
            if (!first) {
                ctx.takeScreenshot("etappe-2-neuer-wegpunkt");
                press(ctx, "wp_save");
            }
            press(ctx, "panel_close");
            ctx.setScreen(() -> null);
        }
    }

    private static void photo(ClientGameTestContext ctx, net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext server) {
        ctx.runOnClient(mc -> {
            BufferedImage image = new BufferedImage(320, 180, BufferedImage.TYPE_INT_RGB);
            var g = image.createGraphics();
            g.setColor(new Color(0x6FA8DC));
            g.fillRect(0, 0, 320, 110);
            g.setColor(new Color(0x6AA84F));
            g.fillRect(0, 110, 320, 70);
            g.dispose();
            try {
                Path folder = Files.createDirectories(mc.gameDirectory.toPath().resolve("screenshots"));
                Path file = folder.resolve("etappe-foto.png");
                ImageIO.write(image, "png", file.toFile());
                PhotoFeature.takenForTest(file);
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        });
        ctx.waitTicks(10);
        ctx.takeScreenshot("etappe-3-foto-frage");
        ctx.runOnClient(mc -> PhotoFeature.answerForTest("keep"));
        need(ctx.computeOnClient(mc -> PhotoFeature.photos().size()) == 1, "the photo was not kept");
        // Weg von der Stelle des Fotos: sonst verdeckt der eigene Kopf das Zeichen.
        server.runCommand("execute as @p at @s run tp @s ~12 ~ ~");
        ctx.waitTicks(10);
        ctx.setScreen(MapScreen::new);
        ctx.waitTicks(20);
        ctx.takeScreenshot("etappe-4-fotomarker");
        double[] at = ctx.computeOnClient(mc -> {
            var photo = PhotoFeature.photos().getFirst();
            MapScreen screen = (MapScreen) mc.gui.screen();
            return new double[] {screen.screenX(photo.x() + 0.5), screen.screenZ(photo.z() + 0.5)};
        });
        cursor(ctx, at[0], at[1]);
        ctx.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
        ctx.waitTicks(8);
        ctx.takeScreenshot("etappe-5-foto-menue");
        press(ctx, "photo_view");
        ctx.waitFor(mc -> mc.gui.screen() instanceof PictureViewScreen view && view.loaded(), 200);
        ctx.takeScreenshot("etappe-6-foto-gross");
        // Herausgezoomt wird das Fotozeichen kleiner, ganz weit draußen verschwindet es.
        int[] spot = ctx.computeOnClient(mc -> new int[] {PhotoFeature.photos().getFirst().x(), PhotoFeature.photos().getFirst().z()});
        double[] zooms = {0.35, 0.12, 4};
        for (int i = 0; i < 2; i++) {
            double zoom = zooms[i];
            ctx.runOnClient(mc -> MapScreen.lookAt(spot[0], spot[1], zoom));
            ctx.setScreen(MapScreen::new);
            ctx.waitTicks(20);
            ctx.takeScreenshot("etappe-6a-foto-zoom-" + i);
        }
        ctx.runOnClient(mc -> MapScreen.lookAt(spot[0], spot[1], zooms[2]));
        // In der Galerie steht der Screenshot neben den Kartenbildern, als solcher gekennzeichnet.
        ctx.setScreen(() -> new GalleryScreen(null));
        ctx.waitTicks(30);
        ctx.takeScreenshot("etappe-6b-galerie");
        ctx.setScreen(() -> null);
    }

    private static void connected(ClientGameTestContext ctx, int[] pos) {
        String village = "'x':" + (pos[0] + 20) + ",'z':" + (pos[1] - 10);
        ctx.runOnClient(mc -> {
            Members.welcomeForTest(new Sender.Welcome(true, new JsonArray(), 1, "besitzer", true, 0, false,
                    Set.of("aufgabenfelder", "aufgabensymbol", "gruppen", "fotos", "wegpunktbilder")));
            access(new Members.Access("s26", "test"));
            Requests.useServer(request -> {
                JsonObject answer = new JsonObject();
                answer.addProperty("ok", true);
                return CompletableFuture.completedFuture(answer);
            });
            object("set1", "waypoint_set", "'daten':{'name':'Insel'}");
            object("ort1", "waypoint", "'daten':{'set':'set1','titel':'Inseldorf','positionen':{'overworld':{" + village + "}},"
                    + "'beschreibung':'Die Mitte der Insel mit Markt und Bahnhof.','mitglieder':'Alex, Steve'}");
            object("ort2", "waypoint", "'daten':{'set':'set1','titel':'Steves Haus','farbe':'#4a90e2','positionen':{'overworld':{'x':"
                    + (pos[0] - 20) + ",'z':" + (pos[1] + 15) + "}}}");
            object("auf1", "task", "'daten':{'titel':'Markt ausbauen','status':'uebernommen','bereich':'dorf','kategorie':'bauen',"
                    + "'bauart':'vorlage','vorlage':'Marktstand','plaetze':0,'uebernommen':[{'id':'a1','name':'Alex'},{'id':'b2','name':'Steve'}]}");
            object("grp1", "board", "'daten':{'name':'Bautrupp','leiter':{'id':'a1','name':'Alex'},'mitglieder':[{'id':'b2','name':'Steve'}]}");
            object("bild1", "foto", "'ort':{'x':" + (pos[0] + 5) + ",'y':-60,'z':" + (pos[1] + 20) + "},"
                    + "'erstelltVon':{'id':'a1','name':'Alex'},'daten':{'blob':'abc','richtung':90,'zustand':'wartet'}");
        });
        ctx.setScreen(MapScreen::new);
        ctx.waitTicks(20);
        ctx.takeScreenshot("etappe-7-karte-verbunden");

        double[] at = ctx.computeOnClient(mc -> {
            MapScreen screen = (MapScreen) mc.gui.screen();
            return new double[] {screen.screenX(pos[0] + 20.5), screen.screenZ(pos[1] - 9.5)};
        });
        cursor(ctx, at[0], at[1]);
        ctx.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        ctx.waitTicks(10);
        ctx.takeScreenshot("etappe-8-infotafel");
        ctx.runOnClient(mc -> need(Features.all().stream().filter(InfoBoard.class::isInstance).map(InfoBoard.class::cast)
                .anyMatch(board -> board.press("info_details")), "no info board"));
        ctx.waitTicks(10);
        ctx.takeScreenshot("etappe-9-infotafel-mehr");
        ctx.setScreen(() -> null);

        // Fotos verbunden: das eigene lässt sich teilen, ein fremdes darf die Verwaltung zurückziehen oder löschen.
        String[] names = {"etappe-9b-foto-eigen", "etappe-9c-foto-fremd"};
        for (int i = 0; i < names.length; i++) {
            boolean own = i == 0;
            ctx.setScreen(MapScreen::new);
            ctx.waitTicks(20);
            double[] mark = ctx.computeOnClient(mc -> {
                MapScreen screen = (MapScreen) mc.gui.screen();
                if (!own) return new double[] {screen.screenX(pos[0] + 5.5), screen.screenZ(pos[1] + 20.5)};
                var photo = PhotoFeature.photos().getFirst();
                return new double[] {screen.screenX(photo.x() + 0.5), screen.screenZ(photo.z() + 0.5)};
            });
            cursor(ctx, mark[0], mark[1]);
            ctx.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
            ctx.waitFor(mc -> mc.gui.screen() instanceof PictureViewScreen, 100);
            ctx.waitTicks(20);
            ctx.takeScreenshot(names[i]);
            ctx.setScreen(() -> null);
        }

        // Aufgaben: Symbol auf der Karte, Formular wie beim Wegpunkt, Liste am Inventar mit Rückfrage.
        ctx.runOnClient(mc -> object("auf2", "task", "'welt':1,'dimension':'overworld','ort':{'x':" + (pos[0] - 8) + ",'y':64,'z':" + (pos[1] - 8)
                + "},'daten':{'titel':'Eisenfarm bauen','status':'offen','icon':'mc-iron_block','beschreibung':'Hinter dem Lager, mit Trichtern und zwei Kisten.'}"));
        open(ctx, "tasks");
        ctx.takeScreenshot("etappe-aufgabe-1-liste");
        press(ctx, "task_new");
        ctx.takeScreenshot("etappe-aufgabe-2-formular");
        press(ctx, "task_symbol");
        ctx.getInput().typeChars("");
        ctx.takeScreenshot("etappe-aufgabe-3-symbole");
        press(ctx, "task_cancel");
        ctx.setScreen(() -> null);
        ctx.setScreen(MapScreen::new);
        ctx.waitTicks(20);
        ctx.takeScreenshot("etappe-aufgabe-3b-karte");
        ctx.setScreen(() -> null);
        ctx.runOnClient(mc -> object("ev1", "event", "'daten':{'name':'XP Event','zustand':'aktiv'}"));
        ctx.setScreen(() -> new net.minecraft.client.gui.screens.inventory.InventoryScreen(net.minecraft.client.Minecraft.getInstance().player));
        ctx.waitTicks(10);
        double[] row = ctx.computeOnClient(mc -> new double[] {mc.getWindow().getGuiScaledWidth() / 2.0 - 140, mc.getWindow().getGuiScaledHeight() / 2.0});
        cursor(ctx, row[0], row[1]);
        ctx.waitTicks(5);
        ctx.takeScreenshot("etappe-aufgabe-4-inventar");
        ctx.setScreen(() -> null);

        open(ctx, "waypoints");
        press(ctx, "wp_people");
        ctx.takeScreenshot("etappe-10-mitglieder");
        ctx.setScreen(() -> null);

        open(ctx, "tasks");
        ctx.takeScreenshot("etappe-11-aufgaben");
        press(ctx, "task_new");
        press(ctx, "task_category");
        press(ctx, "task_category");
        press(ctx, "task_build");
        ctx.takeScreenshot("etappe-12-aufgabe-neu");
        press(ctx, "task_cancel");
        ctx.setScreen(() -> null);

        open(ctx, "boards");
        ctx.takeScreenshot("etappe-13-gruppen");
        ctx.setScreen(() -> null);

        open(ctx, "inbox");
        ctx.takeScreenshot("etappe-14-fotoanfrage");
        press(ctx, "photo_ok_0");
        ctx.setScreen(() -> null);
    }

    private static void open(ClientGameTestContext ctx, String tab) {
        ctx.setScreen(MapScreen::new);
        ctx.waitTicks(20);
        ctx.runOnClient(mc -> ((MapScreen) mc.gui.screen()).open(tab));
        ctx.waitTicks(10);
    }

    /** Legt ein Objekt an, wie es vom Kartenserver käme; Anführungszeichen dürfen einfach sein. */
    private static void object(String id, String type, String rest) {
        JsonObject object = JsonParser.parseString(("{'id':'" + id + "','typ':'" + type + "','rev':1,'welt':1,'dimension':'overworld',"
                + "'sichtbarkeit':'geschuetzt','erstelltAm':'2026-12-27T10:00:00Z'," + rest + "}").replace('\'', '"')).getAsJsonObject();
        JsonObject event = new JsonObject();
        event.addProperty("objektId", id);
        event.add("objekt", object);
        Members.objects().event(event);
    }

    private static void access(Members.Access value) {
        try {
            var field = Members.class.getDeclaredField("access");
            field.setAccessible(true);
            field.set(null, value);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** Knopf {@code i} des Zeichnens: die Spalte rechts, die Werkzeuge links daneben. */
    private static void tool(ClientGameTestContext ctx, int i) {
        int[] at = ctx.computeOnClient(mc -> ((MapScreen) mc.gui.screen()).rail("draw"));
        cursor(ctx, at[0] - i * 22 + 10, at[1] + 10);
        ctx.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        ctx.waitTicks(5);
    }

    private static void stroke(ClientGameTestContext ctx, double y) {
        cursor(ctx, 110, y);
        ctx.getInput().holdMouse(InputConstants.MOUSE_BUTTON_LEFT);
        ctx.waitTicks(3);
        for (int i = 1; i <= 8; i++) {
            cursor(ctx, 110 + i * 14, y + (i % 2) * 14);
            ctx.waitTicks(3);
        }
        ctx.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
        ctx.waitTicks(8);
    }

    private static double[] size(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> new double[] {mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight()});
    }

    private static void press(ClientGameTestContext ctx, String id) {
        ctx.runOnClient(mc -> need(((MapScreen) mc.gui.screen()).press(id, 0.5), "nothing to press: " + id));
        ctx.waitTicks(8);
    }

    private static void cursor(ClientGameTestContext ctx, double x, double y) {
        double scale = ctx.computeOnClient(mc -> (double) mc.getWindow().getGuiScale());
        ctx.getInput().setCursorPos(x * scale, y * scale);
        ctx.waitTicks(2);
    }

    private static void need(boolean right, String what) {
        if (!right) throw new AssertionError("Etappe scene: " + what);
    }
}

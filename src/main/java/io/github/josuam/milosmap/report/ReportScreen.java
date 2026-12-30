package io.github.josuam.milosmap.report;

import io.github.josuam.milosmap.Keep;
import com.google.gson.JsonObject;
import io.github.josuam.milosmap.mapscreen.CompatScreen;
import io.github.josuam.milosmap.mapscreen.GuiStyle;
import io.github.josuam.milosmap.share.Diagnostics;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/** Zeigt alles, was der Fehlerbericht enthält, und sendet erst auf „Senden“. */
public final class ReportScreen extends CompatScreen {
    private static final int LINE = 10, TOP = 86, BOTTOM = 46, NOTE_Y = 47;

    private final Screen parent;
    private JsonObject data;
    private List<String> plain = List.of();
    private final List<FormattedCharSequence> wrapped = new ArrayList<>();
    private int scroll;
    private double wheel;
    private String note = "";
    private Component status;
    private boolean sent;
    /** Ob auf diesen Bericht geantwortet werden kann. */
    private boolean reply;
    private Button send, back;
    private EditBox input;

    ReportScreen(Screen parent) {
        super(Component.translatable("milosmap_report.title"));
        this.parent = parent;
        JsonObject game = Report.game();
        CompletableFuture.supplyAsync(() -> {
            JsonObject whole = Report.files(game);
            return new Object[]{whole, Report.lines(whole)};
        }).whenComplete((done, error) -> Minecraft.getInstance().execute(() -> {
            if (error != null) {
                status = Component.translatable("milos_map.diagnostics.failed").withStyle(net.minecraft.ChatFormatting.RED);
                return;
            }
            data = (JsonObject) done[0];
            @SuppressWarnings("unchecked") List<String> lines = (List<String>) done[1];
            plain = lines;
            wrap();
        }));
    }

    /** Was gesendet würde, sobald es zusammengestellt ist; sonst {@code null}. */
    public JsonObject data() { return data; }

    private int boxWidth() { return Math.min(width - 20, 600); }

    @Override
    protected void init() {
        int w = boxWidth(), x = (width - w) / 2;
        EditBox box = this.input = new EditBox(font, x, NOTE_Y, w, 20, Component.translatable("milosmap_report.note"));
        box.setMaxLength(Report.NOTE_CHARS);
        box.setHint(Component.translatable("milosmap_report.hint"));
        if (note.isEmpty() && !sent) note = Keep.get("report.note");
        box.setValue(note);
        box.setResponder(value -> {
            note = value;
            Keep.put("report.note", value);
        });
        if (!sent) {
            addRenderableWidget(box);
            setInitialFocus(box);
        }
        int half = Math.min(150, w / 2 - 4);
        send = Button.builder(Component.translatable("milosmap_report.send"), b -> send())
                .bounds(width / 2 - half - 4, height - 26, half, 20).build();
        if (!sent) addRenderableWidget(send);
        back = addRenderableWidget(Button.builder(Component.translatable(sent ? "gui.done" : "gui.cancel"), b -> onClose())
                .bounds(sent ? width / 2 - half / 2 : width / 2 + 4, height - 26, half, 20).build());
        if (!sent && !Inquiries.all().isEmpty()) {
            int unread = Inquiries.unread();
            addRenderableWidget(Button.builder(unread > 0 ? Component.translatable("milosmap_report.messages.new", unread)
                            : Component.translatable("milosmap_report.messages"), b -> Minecraft.getInstance().setScreenAndShow(new InquiryScreen(parent)))
                    .bounds(width - 96, 2, 92, 16).build());
        }
        wrap();
        tick();
    }

    private void wrap() {
        wrapped.clear();
        if (width == 0) return;
        for (String line : plain) {
            List<FormattedCharSequence> parts = font.split(Component.literal(line), boxWidth() - 14);
            if (parts.isEmpty()) wrapped.add(FormattedCharSequence.EMPTY);
            else wrapped.addAll(parts);
        }
        scrollTo(scroll);
    }

    private int visible() { return Math.max(1, (height - TOP - BOTTOM - 8) / LINE); }

    private void scrollTo(int line) {
        scroll = Math.max(0, Math.min(line, wrapped.size() - visible()));
    }

    @Override
    public void tick() {
        if (send == null) return;
        send.active = data != null && !sent && Diagnostics.blocked() == null;
    }

    private void send() {
        if (data == null || sent) return;
        JsonObject whole = data.deepCopy();
        String words = Cleaner.secrets(note.strip(), System.getProperty("user.name"));
        if (!words.isEmpty()) whole.addProperty("notiz", words.length() <= Report.NOTE_CHARS ? words : words.substring(0, Report.NOTE_CHARS));
        Report.fit(whole);
        send.active = false;
        String kept = whole.has("notiz") ? whole.get("notiz").getAsString() : "";
        Diagnostics.send(whole, message -> status = message, (to, answer) -> {
            Keep.put("report.note", "");
            done(Inquiries.add(to, answer, kept));
        });
    }

    /** Die Ansicht nach dem Senden (auch für den Spieltest): „Fertig“ steht dann allein in der Mitte. */
    public void done(boolean reply) {
        this.reply = reply;
        sent = true;
        status = null;
        rebuildWidgets();
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        // Ein Trackpad meldet viele winzige Bewegungen: gesammelt statt jede auf 0 gerundet.
        wheel += scrollY * 3;
        int lines = (int) wheel;
        wheel -= lines;
        scrollTo(scroll - lines);
        return true;
    }

    @Override
    protected void drawScreen(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        g.fill(0, 0, width, height, 0xF00E1216);
        int w = boxWidth(), x = (width - w) / 2, bottom = height - BOTTOM;
        g.centeredText(font, title.getString(), width / 2, 8, 0xFFFFFFFF);
        if (sent) {
            drawSent(g, x, w);
            drawWidgets(g);
            return;
        }
        g.centeredText(font, Component.translatable("milosmap_report.intro").getString(), width / 2, 21, 0xFF9FB0C0);
        g.text(font, Component.translatable("milosmap_report.note"), x, NOTE_Y - 11, GuiStyle.ACCENT);
        g.fill(x - 2, NOTE_Y - 2, x + w + 2, NOTE_Y + 22, GuiStyle.ACCENT);
        g.text(font, Component.translatable("milosmap_report.also"), x, TOP - 11, 0xFF9FB0C0);
        g.fill(x, TOP, x + w, bottom, 0xFF05070A);
        if (data == null && status == null) g.centeredText(font, Component.translatable("milosmap_report.collecting").getString(), width / 2, TOP + 10, 0xFF9FB0C0);
        for (int i = 0; i < visible() && scroll + i < wrapped.size(); i++)
            g.text(font, wrapped.get(scroll + i), x + 6, TOP + 5 + i * LINE, 0xFFD6DEE6);
        if (wrapped.size() > visible()) {
            int track = bottom - TOP - 4, size = Math.max(8, track * visible() / wrapped.size());
            int at = TOP + 2 + (track - size) * scroll / (wrapped.size() - visible());
            g.fill(x + w - 4, at, x + w - 2, at + size, 0xFF6B7885);
        }
        if (status != null) g.centeredText(font, status, width / 2, bottom + 6, 0xFFFFFFFF);
        drawWidgets(g);
    }

    /** Nach dem Senden statt des Formulars: was nun passiert und wo eine Rückmeldung auftauchen kann. */
    private void drawSent(GuiGraphicsExtractor g, int x, int w) {
        int y = 36;
        g.centeredText(font, Component.translatable("milosmap_report.done"), width / 2, y, GuiStyle.GOOD);
        y += 18;
        for (String key : new String[] {"milosmap_report.done.who", reply ? "milosmap_report.done.reply" : "milosmap_report.done.ask"}) {
            for (FormattedCharSequence line : font.split(Component.translatable(key), Math.min(w, 320))) {
                g.centeredText(font, line, width / 2, y, 0xFFD6DEE6);
                y += LINE;
            }
            y += 6;
        }
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreenAndShow(parent);
    }
}

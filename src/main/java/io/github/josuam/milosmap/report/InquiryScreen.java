package io.github.josuam.milosmap.report;

import io.github.josuam.milosmap.mapscreen.CompatScreen;
import io.github.josuam.milosmap.mapscreen.GuiStyle;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/** Der Verlauf zu einem Fehlerbericht: lesen, was der Entwickler fragt, und zurückschreiben. */
public final class InquiryScreen extends CompatScreen {
    private static final int LINE = 10, TOP = 40, BOTTOM = 66;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM. HH:mm").withZone(ZoneId.systemDefault());

    private record Row(FormattedCharSequence text, int color) {}

    private final Screen parent;
    private final List<Row> rows = new ArrayList<>();
    private Inquiries.Inquiry shown;
    private List<Inquiries.Message> wrappedFor;
    private String typed = "";
    private Component status;
    private boolean sending;
    /** Zeilen von unten weg: 0 zeigt das Neueste. */
    private int up;
    private double wheel;
    private Button send;
    private EditBox input;

    InquiryScreen(Screen parent) {
        super(Component.translatable("milosmap_report.reply.title"));
        this.parent = parent;
        List<Inquiries.Inquiry> all = Inquiries.all();
        shown = all.stream().filter(Inquiries.Inquiry::unread).findFirst().orElse(all.isEmpty() ? null : all.getFirst());
        Inquiries.refresh();
    }

    private int boxWidth() { return Math.min(width - 20, 440); }

    @Override
    protected void init() {
        int w = boxWidth(), x = (width - w) / 2, half = Math.min(150, w / 2 - 4);
        wrappedFor = null;
        send = null;
        input = null;
        List<Inquiries.Inquiry> all = Inquiries.all();
        if (all.size() > 1) {
            addRenderableWidget(Button.builder(Component.literal("<"), b -> turn(1)).bounds(x, 20, 16, 16).build());
            addRenderableWidget(Button.builder(Component.literal(">"), b -> turn(-1)).bounds(x + w - 16, 20, 16, 16).build());
        }
        addRenderableWidget(Button.builder(Component.translatable("milosmap_report.reply.new"),
                b -> Minecraft.getInstance().setScreenAndShow(new ReportScreen(parent))).bounds(width - 96, 2, 92, 16).build());
        if (shown != null && !shown.closed()) {
            input = new EditBox(font, x, height - 50, w, 20, Component.translatable("milosmap_report.reply.input"));
            input.setMaxLength(Inquiries.TEXT_CHARS);
            input.setHint(Component.translatable("milosmap_report.reply.input"));
            input.setValue(typed);
            input.setResponder(value -> typed = value);
            addRenderableWidget(input);
            setInitialFocus(input);
            send = addRenderableWidget(Button.builder(Component.translatable("milosmap_report.send"), b -> send())
                    .bounds(width / 2 - half - 4, height - 26, half, 20).build());
        }
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
                .bounds(send == null ? width / 2 - half / 2 : width / 2 + 4, height - 26, half, 20).build());
        tick();
    }

    /** Zu einem älteren (1) oder neueren (-1) Bericht. */
    private void turn(int by) {
        List<Inquiries.Inquiry> all = Inquiries.all();
        shown = all.get(Math.floorMod(all.indexOf(shown) + by, all.size()));
        typed = "";
        status = null;
        up = 0;
        rebuildWidgets();
    }

    @Override
    public void tick() {
        if (send != null) send.active = !sending && !typed.isBlank();
        if (shown != null && shown.closed() && input != null) rebuildWidgets();
    }

    private void send() {
        String words = typed.strip();
        if (shown == null || sending || words.isEmpty()) return;
        sending = true;
        status = null;
        Inquiries.Inquiry to = shown;
        Inquiries.write(to, words, problem -> {
            sending = false;
            status = problem;
            if (problem != null || shown != to) return;
            typed = "";
            up = 0;
            if (input != null) input.setValue("");
        });
    }

    private void wrap() {
        if (shown == null || shown.messages() == wrappedFor) return;
        wrappedFor = shown.messages();
        rows.clear();
        for (Inquiries.Message message : wrappedFor) {
            String who = Component.translatable(message.developer() ? "milosmap_report.reply.developer" : "milosmap_report.reply.you").getString();
            rows.add(new Row(Component.literal(who + " · " + TIME.format(Instant.ofEpochMilli(message.time()))).getVisualOrderText(),
                    message.developer() ? GuiStyle.ACCENT : 0xFF9FB0C0));
            for (FormattedCharSequence line : font.split(Component.literal(message.text()), boxWidth() - 14)) rows.add(new Row(line, 0xFFD6DEE6));
            rows.add(new Row(FormattedCharSequence.EMPTY, 0));
        }
        if (!rows.isEmpty()) rows.removeLast();
    }

    private int visible() { return Math.max(1, (height - TOP - BOTTOM - 8) / LINE); }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        wheel += scrollY * 3;
        int lines = (int) wheel;
        wheel -= lines;
        up = Math.max(0, Math.min(up + lines, rows.size() - visible()));
        return true;
    }

    @Override
    protected void drawScreen(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        g.fill(0, 0, width, height, 0xF00E1216);
        int w = boxWidth(), x = (width - w) / 2, bottom = height - BOTTOM;
        g.centeredText(font, title.getString(), width / 2, 8, 0xFFFFFFFF);
        g.fill(x, TOP, x + w, bottom, 0xFF05070A);
        if (shown != null) {
            Inquiries.read(shown);
            String about = Component.translatable("milosmap_report.reply.from", TIME.format(Instant.ofEpochMilli(shown.sentAt()))).getString()
                    + (shown.note().isBlank() ? "" : ": " + shown.note().replace('\n', ' '));
            int room = w - 44;
            if (font.width(about) > room) about = font.plainSubstrByWidth(about, room - font.width("…")) + "…";
            g.centeredText(font, about, width / 2, 24, 0xFF9FB0C0);
            wrap();
            if (rows.isEmpty()) g.centeredText(font, Component.translatable("milosmap_report.reply.none").getString(), width / 2, TOP + 10, 0xFF9FB0C0);
            int count = Math.min(visible(), rows.size()), first = Math.max(0, rows.size() - count - up);
            for (int i = 0; i < count; i++) g.text(font, rows.get(first + i).text(), x + 6, TOP + 5 + i * LINE, rows.get(first + i).color());
        }
        Component note = shown != null && shown.closed() ? Component.translatable("milosmap_report.reply.closed") : status;
        if (note != null) g.centeredText(font, note.getString(), width / 2, bottom + 4, 0xFFFF9E9E);
        drawWidgets(g);
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreenAndShow(parent);
    }
}

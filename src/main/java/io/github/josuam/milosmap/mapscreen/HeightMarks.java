package io.github.josuam.milosmap.mapscreen;

import io.github.josuam.milosmap.Settings;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntUnaryOperator;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Kleine Sprungziele am Höhenregler, auf gleicher Höhe nebeneinander. Erzmarken sind Richtwerte der normalen Weltgenerierung. */
final class HeightMarks {
    private record Mark(ItemStack stack, int height, boolean ore) {
        Mark(Item item, int height, boolean ore) { this(new ItemStack(item), height, ore); }
    }

    private record Placed(Mark mark, int x, int y) {}

    private static final List<Mark> OVERWORLD = List.of(
            new Mark(Items.GRASS_BLOCK, 64, false), new Mark(Items.WATER_BUCKET, 63, false),
            new Mark(Items.DEEPSLATE, 0, false), new Mark(Items.BEDROCK, -60, false),
            new Mark(Items.EMERALD, 232, true), new Mark(Items.COAL, 96, true), new Mark(Items.RAW_COPPER, 48, true),
            new Mark(Items.RAW_IRON, 16, true), new Mark(Items.LAPIS_LAZULI, 0, true), new Mark(Items.RAW_GOLD, -16, true),
            new Mark(Items.DIAMOND, -59, true), new Mark(Items.REDSTONE, -59, true));
    private static final List<Mark> NETHER = List.of(
            new Mark(Items.BEDROCK, 127, false), new Mark(Items.LAVA_BUCKET, 32, false),
            new Mark(Items.ANCIENT_DEBRIS, 16, true), new Mark(Items.BEDROCK, 5, false));

    private final List<Placed> marks = new ArrayList<>();
    private int track;

    void layout(String dimension, int x, IntUnaryOperator at) {
        marks.clear();
        track = x;
        boolean ores = Boolean.parseBoolean(Settings.option("height.ores", "true"));
        List<Mark> choices = switch (dimension) {
            case "minecraft_overworld" -> OVERWORLD;
            case "minecraft_the_nether" -> NETHER;
            default -> List.of();
        };
        for (Mark mark : choices) {
            if (mark.ore && !ores) continue;
            int y = at.applyAsInt(mark.height), left = x + 48;
            while (taken(left, y)) left += 11;
            marks.add(new Placed(mark, left, y));
        }
    }

    private boolean taken(int x, int y) {
        for (Placed m : marks) if (m.x == x && Math.abs(m.y - y) < 11) return true;
        return false;
    }

    Integer at(double x, double y) {
        for (Placed p : marks) if (GuiStyle.inside(x, y, p.x, p.y - 5, 10, 10)) return p.mark.height;
        return null;
    }

    void draw(GuiGraphicsExtractor g, MapScreen screen, int mx, int my) {
        for (Placed p : marks) g.fill(track + 6, p.y, p.x + 1, p.y + 1, GuiStyle.WHITE);
        for (Placed p : marks) {
            GuiStyle.panel(g, p.x, p.y - 5, 10, 10);
            g.pose().pushMatrix();
            g.pose().scale(0.5f, 0.5f);
            g.item(p.mark.stack, (p.x + 1) * 2, (p.y - 4) * 2);
            g.pose().popMatrix();
            if (GuiStyle.inside(mx, my, p.x, p.y - 5, 10, 10)) {
                String note = p.mark.stack.getHoverName().getString() + " · Y " + p.mark.height;
                GuiStyle.tooltip(g, screen.font(), note, p.x - screen.font().width(note) - 12, p.y - 7, screen.width, screen.height);
            }
        }
    }
}

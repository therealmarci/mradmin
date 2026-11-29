package at.marcelr.mradmin.gui;

import at.marcelr.mradmin.MRAdmin;
import at.marcelr.mradmin.Messages;
import at.marcelr.mradmin.events.AdventCalendar;
import at.marcelr.mradmin.events.WinterCalendar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static at.marcelr.mradmin.Messages.tag;

/**
 * /adventkalender: the 24 doors in four rows of six, symmetric around a middle column of fir. Closed doors show their
 * day, open ones their text and items (click collects them), collected ones a tick. Top row: info, bottom: close.
 */
public final class AdventMenu extends Menu {

    /** Door slots: columns 1-3 and 5-7 of rows 1-4. */
    private static final int[] SLOTS = new int[AdventCalendar.DOORS];

    static {
        int i = 0;
        for (int row = 1; row <= 4; row++) {
            for (int col : new int[] {1, 2, 3, 5, 6, 7}) {
                SLOTS[i++] = row * 9 + col;
            }
        }
    }

    public AdventMenu(MRAdmin plugin, Player viewer) {
        super(plugin, viewer, 6, plugin.messages().as(viewer, () -> plugin.messages().get("gui-title-advent")));
    }

    @Override
    protected void draw() {
        Messages m = plugin.messages();
        m.run(viewer, () -> {
            LocalDate today = LocalDate.now(plugin.settings().zone());
            int open = WinterCalendar.openDoors(today);
            Set<Integer> taken = plugin.advent().claimed(viewer.getUniqueId(), today);
            AdventCalendar calendar = plugin.advent();
            int withItems = 0;
            for (int n = 1; n <= AdventCalendar.DOORS; n++) {
                if (!calendar.door(n).items().isEmpty()) {
                    withItems++;
                }
            }
            set(4, Items.of(Material.SPRUCE_SAPLING).name(m.item("advent-info-name"))
                    .lore(m.lore("advent-info-lore", tag("n", taken.size()), tag("total", withItems))).build());
            for (int n = 1; n <= AdventCalendar.DOORS; n++) {
                int door = n;
                set(SLOTS[n - 1], doorItem(n, open, taken.contains(n), today), click -> take(door));
            }
            for (int row = 1; row <= 4; row++) {
                set(row * 9 + 4, Items.filler(row % 2 == 0 ? Material.GREEN_STAINED_GLASS_PANE : Material.RED_STAINED_GLASS_PANE));
            }
            set(49, Items.of(Material.BARRIER).name(m.item("gui-close")).build(), click -> viewer.closeInventory());
            for (int row = 0; row < 6; row++) {
                fillRow(row);
            }
        });
    }

    private ItemStack doorItem(int n, int open, boolean taken, LocalDate today) {
        Messages m = plugin.messages();
        AdventCalendar.Door door = plugin.advent().door(n);
        Component name = m.item("advent-door-name", tag("n", n));
        ItemStack item;
        if (n > open) {
            item = Items.of(Material.CHEST).name(name).lore(m.item("advent-door-locked", tag("n", n))).build();
        } else if (taken) {
            item = Items.of(Material.LIGHT_GRAY_STAINED_GLASS_PANE).name(name).lore(m.item("advent-door-taken")).build();
        } else if (door.items().isEmpty()) {
            Items paper = Items.of(Material.PAPER).name(name).lore(text(door.text()));
            item = paper.lore(m.item("advent-door-empty")).build();
        } else {
            boolean isToday = today.getMonthValue() == 12 && today.getDayOfMonth() == n;
            Items gift = Items.of(n % 2 == 0 ? Material.LIME_BUNDLE : Material.RED_BUNDLE).name(name).glint(isToday);
            if (isToday) {
                gift.lore(m.item("advent-door-today"));
            }
            gift.lore(text(door.text()));
            for (ItemStack content : door.items()) {
                gift.lore(Component.text("• " + content.getAmount() + "× ", NamedTextColor.GRAY)
                        .append(content.effectiveName().colorIfAbsent(NamedTextColor.WHITE))
                        .decoration(TextDecoration.ITALIC, false));
            }
            item = gift.lore(m.item("advent-door-take")).build();
        }
        item.setAmount(n);
        return item;
    }

    /** The door's text, without Markdown signs, in at most two short lines. */
    private static List<Component> text(String text) {
        String plain = text.replaceAll("[*_#`>]", "").replaceAll("\\[([^]]*)]\\([^)]*\\)", "$1").replaceAll("\\s+", " ").trim();
        List<Component> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : plain.split(" ")) {
            if (word.isEmpty()) {
                continue;
            }
            if (line.length() + word.length() + 1 > 36) {
                lines.add(Component.text(line.toString(), NamedTextColor.WHITE).decoration(TextDecoration.ITALIC, false));
                line.setLength(0);
                if (lines.size() == 2) {
                    break;
                }
            }
            if (!line.isEmpty()) {
                line.append(' ');
            }
            line.append(word);
        }
        if (lines.size() < 2 && !line.isEmpty()) {
            lines.add(Component.text(line.toString(), NamedTextColor.WHITE).decoration(TextDecoration.ITALIC, false));
        } else if (lines.size() == 2 && !line.isEmpty()) {
            lines.set(1, lines.get(1).append(Component.text(" …")));
        }
        return lines;
    }

    private void take(int n) {
        LocalDate today = LocalDate.now(plugin.settings().zone());
        Messages m = plugin.messages();
        switch (plugin.advent().claim(viewer, n, today)) {
            case OK -> {
                m.send(viewer, "advent-claimed", tag("n", n));
                sound(Sound.ENTITY_PLAYER_LEVELUP);
            }
            case FULL -> {
                m.send(viewer, "advent-full", tag("n", plugin.advent().door(n).items().size()));
                sound(Sound.ENTITY_VILLAGER_NO);
            }
            case CLOSED -> {
                m.send(viewer, "advent-door-closed", tag("n", n));
                sound(Sound.BLOCK_CHEST_LOCKED);
            }
            case OFF -> {
                m.send(viewer, "advent-closed");
                viewer.closeInventory();
                return;
            }
            default -> clickSound();
        }
        render();
    }
}

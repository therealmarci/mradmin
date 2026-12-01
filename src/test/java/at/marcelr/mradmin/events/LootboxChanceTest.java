package at.marcelr.mradmin.events;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The chances shown on a loot box: weight / sum of all weights, rounded like the web page shows them. */
class LootboxChanceTest {

    @Test
    void percent() {
        assertEquals("70 %", Lootboxes.percent(70, 100));
        assertEquals("5,0 %", Lootboxes.percent(5, 100));
        assertEquals("0,50 %", Lootboxes.percent(1, 200));
        assertEquals("33 %", Lootboxes.percent(1, 3));
        assertEquals("0 %", Lootboxes.percent(1, 0));
    }
}

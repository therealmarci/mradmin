package at.marcelr.mradmin.branding;

import at.marcelr.mradmin.Settings;
import at.marcelr.mradmin.events.WinterCalendar;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Christmas time of the festive events: Advent, doors, greetings, snow and fireworks days; the season values. */
class AdventCalendarTest {

    @Test
    void adventSundays() {
        LocalDate[] a = WinterCalendar.advents(2026);
        assertEquals(LocalDate.of(2026, 11, 29), a[0]);
        assertEquals(LocalDate.of(2026, 12, 20), a[3]);
        // the 24th itself is a Sunday
        assertEquals(LocalDate.of(2028, 12, 24), WinterCalendar.advents(2028)[3]);
    }

    @Test
    void windowAndModes() {
        assertFalse(WinterCalendar.window(LocalDate.of(2026, 11, 28)));
        assertTrue(WinterCalendar.window(LocalDate.of(2026, 11, 29)));
        assertTrue(WinterCalendar.window(LocalDate.of(2027, 1, 6)));
        assertFalse(WinterCalendar.window(LocalDate.of(2027, 1, 7)));
        assertTrue(WinterCalendar.active("winter", LocalDate.of(2027, 6, 1)));
        assertFalse(WinterCalendar.active("auto", LocalDate.of(2027, 6, 1)));
        assertFalse(WinterCalendar.active("none", LocalDate.of(2026, 12, 24)));
    }

    @Test
    void openDoorsAndCatchingUp() {
        assertEquals(0, WinterCalendar.openDoors(LocalDate.of(2026, 11, 30)));
        assertEquals(13, WinterCalendar.openDoors(LocalDate.of(2026, 12, 13)));
        assertEquals(24, WinterCalendar.openDoors(LocalDate.of(2026, 12, 28)));
        assertEquals(24, WinterCalendar.openDoors(LocalDate.of(2027, 1, 6)));
        assertEquals(0, WinterCalendar.openDoors(LocalDate.of(2027, 1, 7)));
        assertEquals(2026, WinterCalendar.christmasYear(LocalDate.of(2027, 1, 3)));
    }

    @Test
    void greetings() {
        assertEquals("advent", WinterCalendar.greeting(LocalDate.of(2026, 12, 13)));
        assertEquals(3, WinterCalendar.adventSunday(LocalDate.of(2026, 12, 13)));
        assertNull(WinterCalendar.greeting(LocalDate.of(2026, 12, 14)));
        assertEquals("christmas", WinterCalendar.greeting(LocalDate.of(2026, 12, 27)));
        assertNull(WinterCalendar.greeting(LocalDate.of(2026, 12, 28)));
        assertEquals("rutsch", WinterCalendar.greeting(LocalDate.of(2026, 12, 31)));
        assertEquals("newyear", WinterCalendar.greeting(LocalDate.of(2027, 1, 1)));
        assertEquals(11, WinterCalendar.daysToEve(LocalDate.of(2026, 12, 13)));
    }

    @Test
    void snowAndFireworkDays() {
        assertFalse(WinterCalendar.snowTime(LocalDate.of(2026, 12, 22)));
        assertTrue(WinterCalendar.snowTime(LocalDate.of(2026, 12, 23)));
        assertTrue(WinterCalendar.snowTime(LocalDate.of(2027, 1, 2)));
        assertFalse(WinterCalendar.snowTime(LocalDate.of(2027, 1, 3)));
        assertTrue(WinterCalendar.fireworkTime(LocalDate.of(2026, 12, 31)));
        assertTrue(WinterCalendar.fireworkTime(LocalDate.of(2027, 1, 1)));
        assertFalse(WinterCalendar.fireworkTime(LocalDate.of(2027, 1, 2)));
    }

    @Test
    void calendarWidgetKeepsOnlyItsTitle() {
        JsonObject data = new JsonObject();
        data.addProperty("title", "Advent");
        data.add("doors", new JsonArray());
        JsonObject w = new JsonObject();
        w.addProperty("type", "advent");
        w.add("data", data);
        JsonArray raw = new JsonArray();
        raw.add(w);
        JsonObject saved = Landing.check(raw, "guests").get(0).getAsJsonObject().getAsJsonObject("data");
        assertEquals("Advent", saved.get("title").getAsString());
        assertFalse(saved.has("doors"));
    }

    @Test
    void seasonValues() {
        assertEquals("winter", Settings.season("christmas"));
        assertEquals("winter", Settings.season("Winter"));
        assertEquals("auto", Settings.season("auto"));
        assertEquals("none", Settings.season("summer"));
        assertEquals("none", Settings.season(null));
    }
}

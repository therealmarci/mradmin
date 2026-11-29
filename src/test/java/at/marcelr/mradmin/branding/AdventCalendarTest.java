package at.marcelr.mradmin.branding;

import at.marcelr.mradmin.Settings;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The Advent calendar widget: 24 doors, closed doors never leave the server; the season values. */
class AdventCalendarTest {

    private static JsonArray calendar(int filled) {
        JsonArray doors = new JsonArray();
        for (int i = 0; i < filled; i++) {
            doors.add("Door " + (i + 1));
        }
        JsonObject data = new JsonObject();
        data.add("doors", doors);
        JsonObject w = new JsonObject();
        w.addProperty("type", "advent");
        w.add("data", data);
        JsonArray raw = new JsonArray();
        raw.add(w);
        return Landing.check(raw, "members");
    }

    @Test
    void alwaysTwentyFourDoors() {
        assertEquals(24, calendar(3).get(0).getAsJsonObject().getAsJsonObject("data").getAsJsonArray("doors").size());
        assertEquals(24, calendar(40).get(0).getAsJsonObject().getAsJsonObject("data").getAsJsonArray("doors").size());
    }

    @Test
    void openDoorsFollowTheDate() {
        assertEquals(0, Landing.openDoors(LocalDate.of(2026, 11, 30)));
        assertEquals(13, Landing.openDoors(LocalDate.of(2026, 12, 13)));
        assertEquals(24, Landing.openDoors(LocalDate.of(2026, 12, 28)));
        assertEquals(24, Landing.openDoors(LocalDate.of(2027, 1, 5)));
        assertEquals(0, Landing.openDoors(LocalDate.of(2027, 2, 1)));
    }

    @Test
    void closedDoorsAreBlanked() {
        JsonArray widgets = calendar(24);
        Landing.hideClosedDoors(widgets, LocalDate.of(2026, 12, 2));
        JsonArray doors = widgets.get(0).getAsJsonObject().getAsJsonObject("data").getAsJsonArray("doors");
        assertEquals("Door 2", doors.get(1).getAsString());
        assertEquals("", doors.get(2).getAsString());
        assertEquals("", doors.get(23).getAsString());
        // the saved page itself stays untouched by a later check
        assertEquals("Door 24", calendar(24).get(0).getAsJsonObject().getAsJsonObject("data").getAsJsonArray("doors").get(23).getAsString());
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

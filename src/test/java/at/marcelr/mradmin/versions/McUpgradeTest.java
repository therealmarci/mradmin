package at.marcelr.mradmin.versions;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class McUpgradeTest {

    private static final List<String> PAPER = List.of("26.4", "26.4.1", "26.3", "26.2", "26.1.2", "1.21.11");

    @Test
    void findsTheNextFamilyAndItsNewestVersion() {
        assertEquals("26.3", McUpgrade.family("26.3.1"));
        assertEquals("26.4", McUpgrade.nextFamily("26.3", PAPER));
        assertEquals("26.4.1", McUpgrade.newestIn("26.4", PAPER));
        assertEquals("26.3", McUpgrade.nextFamily("26.2", PAPER));
        assertNull(McUpgrade.nextFamily("26.4", PAPER));
        // a patch of the own family is no upgrade
        assertNull(McUpgrade.nextFamily("26.4", List.of("26.4.2")));
        assertTrue(McUpgrade.compare("26.10", "26.9") > 0);
    }

    @Test
    void readsTheReleaseFile() {
        var json = JsonParser.parseString("""
                {"upgrades":[{"from":"26.2","to":"26.3","released":true},
                 {"from":"26.3","to":"26.4","released":false,"note":{"de":"Bald","en":"Soon"}}]}""");
        var entry = McUpgrade.pickRelease(json, "26.3", "26.4");
        assertNotNull(entry);
        assertFalse(entry.get("released").getAsBoolean());
        assertNull(McUpgrade.pickRelease(json, "26.3", "26.5"));
        assertNull(McUpgrade.pickRelease(JsonParser.parseString("[]"), "26.3", "26.4"));
    }

    @Test
    void readsTheProxyRange() {
        ProxyPing.Range r = ProxyPing.parse("Velocity 1.7.2-26.4");
        assertNotNull(r);
        assertEquals("Velocity", r.software());
        assertEquals("26.4", r.newest());
        assertNull(ProxyPing.parse("Paper 26.3"));
    }
}

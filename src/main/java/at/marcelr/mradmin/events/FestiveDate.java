package at.marcelr.mradmin.events;

import at.marcelr.mradmin.MRAdmin;
import org.jspecify.annotations.Nullable;

import java.time.LocalDate;

/**
 * "Today" for the festive events (in game and the look in the browser). Normally the real date (general.timezone); for
 * trying the events out a test date can be set under Content -> Festive events (kept in the storage "festive-test"
 * until it is switched off, also across restarts - the snow needs one).
 */
public final class FestiveDate {

    private static final String STORE = "festive-test";

    private final MRAdmin plugin;
    private @Nullable LocalDate test;
    private boolean loaded;

    public FestiveDate(MRAdmin plugin) {
        this.plugin = plugin;
    }

    public LocalDate today() {
        LocalDate t = test();
        return t != null ? t : LocalDate.now(plugin.settings().zone());
    }

    public @Nullable LocalDate test() {
        if (!loaded) {
            loaded = true;
            try {
                String text = plugin.storage().loadState(STORE);
                if (text != null && text.contains("date:")) {
                    test = LocalDate.parse(text.substring(text.indexOf("date:") + 5).trim().replace("'", "").split("\\s")[0]);
                }
            } catch (Exception e) {
                test = null;
            }
        }
        return test;
    }

    /** Sets (or with null removes) the test date. */
    public void set(@Nullable LocalDate date) {
        test = date;
        loaded = true;
        plugin.storage().saveState(STORE, date == null ? "" : "date: '" + date + "'\n");
    }
}

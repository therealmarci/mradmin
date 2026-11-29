package at.marcelr.mradmin.events;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.Month;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;

/**
 * The Christmas time for the festive events, the same rules as the web interface (web/src/lib/season.svelte.js):
 * the window runs from the 1st Sunday of Advent to the 6th of January. Without Bukkit - testable.
 */
public final class WinterCalendar {

    private WinterCalendar() {
    }

    /** The four Sundays of Advent of a year (the 4th is the last Sunday on or before the 24th of December). */
    public static LocalDate[] advents(int year) {
        LocalDate fourth = LocalDate.of(year, Month.DECEMBER, 24).with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY));
        return new LocalDate[] {fourth.minusWeeks(3), fourth.minusWeeks(2), fourth.minusWeeks(1), fourth};
    }

    /** The Christmas year a day belongs to (January counts to the December before). */
    public static int christmasYear(LocalDate day) {
        return day.getMonth() == Month.JANUARY ? day.getYear() - 1 : day.getYear();
    }

    /** Inside 1st Sunday of Advent - 6th January? */
    public static boolean window(LocalDate day) {
        int year = christmasYear(day);
        return !day.isBefore(advents(year)[0]) && !day.isAfter(LocalDate.of(year + 1, Month.JANUARY, 6));
    }

    /** Whether the winter look is on for a mode (none, auto, winter) on this day. */
    public static boolean active(String mode, LocalDate day) {
        return "winter".equals(mode) || ("auto".equals(mode) && window(day));
    }

    /** Number of the Sunday of Advent if the day is one (1-4), otherwise 0. */
    public static int adventSunday(LocalDate day) {
        LocalDate[] sundays = advents(day.getYear());
        for (int i = 0; i < sundays.length; i++) {
            if (sundays[i].equals(day)) {
                return i + 1;
            }
        }
        return 0;
    }

    /** Days until the 24th of December (0 from then on). */
    public static long daysToEve(LocalDate day) {
        LocalDate eve = LocalDate.of(christmasYear(day), Month.DECEMBER, 24);
        return Math.max(0, ChronoUnit.DAYS.between(day, eve));
    }

    /**
     * The greeting of a special day: "advent" (Sundays of Advent), "christmas" (24th-27th December), "rutsch" (31st
     * December), "newyear" (1st January) - otherwise null.
     */
    public static String greeting(LocalDate day) {
        if (adventSunday(day) > 0) {
            return "advent";
        }
        if (day.getMonth() == Month.DECEMBER && day.getDayOfMonth() >= 24 && day.getDayOfMonth() <= 27) {
            return "christmas";
        }
        if (day.getMonth() == Month.DECEMBER && day.getDayOfMonth() == 31) {
            return "rutsch";
        }
        if (day.getMonth() == Month.JANUARY && day.getDayOfMonth() == 1) {
            return "newyear";
        }
        return null;
    }

    /** Snow in game: 23rd December - 2nd January. */
    public static boolean snowTime(LocalDate day) {
        return (day.getMonth() == Month.DECEMBER && day.getDayOfMonth() >= 23)
                || (day.getMonth() == Month.JANUARY && day.getDayOfMonth() <= 2);
    }

    /** Fireworks in game: 31st December and 1st January. */
    public static boolean fireworkTime(LocalDate day) {
        return (day.getMonth() == Month.DECEMBER && day.getDayOfMonth() == 31)
                || (day.getMonth() == Month.JANUARY && day.getDayOfMonth() == 1);
    }

    /**
     * The highest door of the Advent calendar that may be opened: in December up to the day (at most 24), until the
     * 6th of January all of them (catching up), otherwise none.
     */
    public static int openDoors(LocalDate day) {
        if (day.getMonth() == Month.DECEMBER) {
            return Math.min(day.getDayOfMonth(), 24);
        }
        return day.getMonth() == Month.JANUARY && day.getDayOfMonth() <= 6 ? 24 : 0;
    }
}

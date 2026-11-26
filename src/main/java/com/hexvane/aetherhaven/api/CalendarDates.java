package com.hexvane.aetherhaven.api;

import com.hexvane.aetherhaven.hud.AetherhavenCalendar;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Objects;
import javax.annotation.Nonnull;

/**
 * Hook: Aetherhaven's own calendar for addons, so nobody copies the season formula. Four seasons of 28 days; game date
 * {@code 0001-01-01} is Spring 1, Year 1. This wraps the calendar the HUD, the Calendar page and the festivals read,
 * so an addon's date always matches what the player sees.
 *
 * <p>Pure and thread-safe: it reads nothing from the world. Get the game time yourself, for example
 * {@code store.getResource(WorldTimeResource.getResourceType()).getGameDateTime()}.
 */
public final class CalendarDates {
    public static final int DAYS_PER_SEASON = AetherhavenCalendar.DAYS_PER_SEASON;
    public static final int SEASONS_PER_YEAR = AetherhavenCalendar.SEASONS_PER_YEAR;
    public static final int DAYS_PER_YEAR = AetherhavenCalendar.DAYS_PER_YEAR;

    private CalendarDates() {}

    /** The seasons in calendar order. */
    public enum Season {
        SPRING,
        SUMMER,
        AUTUMN,
        WINTER;

        /** The English name the base shows: Spring, Summer, Autumn, Winter. */
        @Nonnull
        public String displayName() {
            return AetherhavenCalendar.Season.values()[ordinal()].displayName();
        }
    }

    /**
     * A day in Aetherhaven's calendar.
     *
     * @param season the season
     * @param day day of the season, 1 to 28
     * @param year year, from 1
     */
    public record Date(@Nonnull Season season, int day, long year) {
        public Date {
            Objects.requireNonNull(season, "season");
            if (day < 1 || day > DAYS_PER_SEASON) {
                throw new IllegalArgumentException("day must be between 1 and " + DAYS_PER_SEASON);
            }
        }

        /** Day of the year, 1 to 112. */
        public int dayOfYear() {
            return season.ordinal() * DAYS_PER_SEASON + day;
        }

        /** The text the base's HUD shows, for example {@code Spring 1, Year 1}. */
        @Nonnull
        public String displayText() {
            return season.displayName() + " " + day + ", Year " + year;
        }
    }

    /** The calendar day of a game date and time, which is what the base's own calendar code takes. */
    @Nonnull
    public static Date of(@Nonnull LocalDateTime gameTime) {
        AetherhavenCalendar.CalendarDate date = AetherhavenCalendar.from(Objects.requireNonNull(gameTime, "gameTime"));
        return new Date(Season.values()[date.season().ordinal()], date.dayOfSeason(), date.year());
    }

    /** The calendar day of a game date. */
    @Nonnull
    public static Date of(@Nonnull LocalDate gameDate) {
        return of(Objects.requireNonNull(gameDate, "gameDate").atStartOfDay());
    }

    /** Midnight of a calendar day as a game date and time: the reverse of {@link #of(LocalDateTime)}. */
    @Nonnull
    public static LocalDateTime toGameTime(@Nonnull Date date) {
        Objects.requireNonNull(date, "date");
        return AetherhavenCalendar.toLocalDateTime(
            AetherhavenCalendar.Season.values()[date.season().ordinal()], date.day(), date.year());
    }
}

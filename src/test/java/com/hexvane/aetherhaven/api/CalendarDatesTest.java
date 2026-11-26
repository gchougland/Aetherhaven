package com.hexvane.aetherhaven.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.hexvane.aetherhaven.hud.AetherhavenCalendar;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

/** The addon calendar is the base's calendar, not a second formula. */
class CalendarDatesTest {
    @Test
    void theEpochIsSpringOneYearOne() {
        CalendarDates.Date date = CalendarDates.of(LocalDate.of(1, 1, 1));
        assertEquals(new CalendarDates.Date(CalendarDates.Season.SPRING, 1, 1L), date);
        assertEquals("Spring 1, Year 1", date.displayText());
        assertEquals(1, date.dayOfYear());
    }

    @Test
    void everyDayOfThreeYearsAgreesWithTheBaseCalendarAndRoundTrips() {
        LocalDateTime start = LocalDate.of(1, 1, 1).atTime(13, 30);
        for (int i = 0; i < CalendarDates.DAYS_PER_YEAR * 3; i++) {
            LocalDateTime time = start.plusDays(i);
            AetherhavenCalendar.CalendarDate base = AetherhavenCalendar.from(time);
            CalendarDates.Date date = CalendarDates.of(time);
            assertEquals(base.season().name(), date.season().name());
            assertEquals(base.dayOfSeason(), date.day());
            assertEquals(base.year(), date.year());
            assertEquals(base.displayText(), date.displayText());
            assertEquals(time.toLocalDate().atStartOfDay(), CalendarDates.toGameTime(date));
        }
    }

    @Test
    void seasonsTurnAfterTwentyEightDays() {
        assertEquals(CalendarDates.Season.SPRING, CalendarDates.of(LocalDate.of(1, 1, 28)).season());
        assertEquals(new CalendarDates.Date(CalendarDates.Season.SUMMER, 1, 1L), CalendarDates.of(LocalDate.of(1, 1, 29)));
        assertEquals(new CalendarDates.Date(CalendarDates.Season.SPRING, 1, 2L), CalendarDates.of(LocalDate.of(1, 1, 1).plusDays(112)));
        assertEquals(4, CalendarDates.Season.values().length);
        assertEquals(AetherhavenCalendar.Season.values().length, CalendarDates.Season.values().length);
    }

    @Test
    void aDayOutsideTheSeasonIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> new CalendarDates.Date(CalendarDates.Season.WINTER, 29, 1L));
    }
}

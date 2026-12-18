/*
 * Copyright 2014-2026  the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *       https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 *  limitations under the License.
 */

package dev.jeka.core.internal.depmanagement.engine;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.*;

class UpdatePolicyTest {

    private static final ZoneId ZONE = ZoneId.systemDefault();

    // Today 15:00, local time
    private final Instant now = LocalDate.now(ZONE).atTime(15, 0).atZone(ZONE).toInstant();

    @Test
    void parse_acceptsMavenValues() {
        assertEquals(UpdatePolicy.DEFAULT, UpdatePolicy.parse(null, "p"));
        assertEquals(UpdatePolicy.DEFAULT, UpdatePolicy.parse(" ", "p"));
        assertEquals(UpdatePolicy.Kind.DAILY, UpdatePolicy.parse("daily", "p").kind());
        assertEquals(UpdatePolicy.Kind.ALWAYS, UpdatePolicy.parse("Always", "p").kind());
        assertEquals(UpdatePolicy.Kind.NEVER, UpdatePolicy.parse("never ", "p").kind());
        UpdatePolicy interval = UpdatePolicy.parse("interval:90", "p");
        assertEquals(UpdatePolicy.Kind.INTERVAL, interval.kind());
        assertEquals(Duration.ofMinutes(90), interval.interval());
    }

    @Test
    void parse_rejectsInvalidValues() {
        for (String invalid : new String[] {"weekly", "interval:", "interval:abc", "interval:-5"}) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> UpdatePolicy.parse(invalid, "jeka.dep.updatePolicy"), invalid);
            assertTrue(e.getMessage().contains("jeka.dep.updatePolicy"));
        }
    }

    @Test
    void isCheckDue_neverChecked_isAlwaysDue() {
        for (String value : new String[] {"always", "daily", "never", "interval:60"}) {
            assertTrue(UpdatePolicy.parse(value, "p").isCheckDue(null, now), value);
        }
    }

    @Test
    void isCheckDue_daily_dueOnceADayFromMidnight() {
        UpdatePolicy daily = UpdatePolicy.DEFAULT;
        Instant todayMorning = LocalDate.now(ZONE).atTime(8, 0).atZone(ZONE).toInstant();
        Instant yesterdayEvening = LocalDate.now(ZONE).minusDays(1).atTime(23, 30).atZone(ZONE).toInstant();

        assertFalse(daily.isCheckDue(todayMorning, now));
        assertTrue(daily.isCheckDue(yesterdayEvening, now));
    }

    @Test
    void isCheckDue_interval_dueWhenElapsed() {
        UpdatePolicy interval = UpdatePolicy.parse("interval:60", "p");

        assertFalse(interval.isCheckDue(now.minus(Duration.ofMinutes(59)), now));
        assertTrue(interval.isCheckDue(now.minus(Duration.ofMinutes(60)), now));
    }

    @Test
    void isCheckDue_alwaysAndNever() {
        Instant justBefore = now.minusSeconds(1);

        assertTrue(UpdatePolicy.parse("always", "p").isCheckDue(justBefore, now));
        assertFalse(UpdatePolicy.parse("never", "p").isCheckDue(now.minus(Duration.ofDays(365)), now));
    }

}

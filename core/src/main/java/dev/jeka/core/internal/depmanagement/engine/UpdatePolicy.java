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

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * How often content that changes in remote repositories is checked again: snapshots, and the version lists used
 * to resolve dynamic versions. Same values as Maven's <code>updatePolicy</code>.
 *
 * @param kind     the policy
 * @param interval the interval, for {@link Kind#INTERVAL} only
 */
record UpdatePolicy(Kind kind, Duration interval) {

    enum Kind {

        /** Checked at each build. */
        ALWAYS,

        /** Checked at the first build of the day. Maven's default. */
        DAILY,

        /** Checked when the interval has elapsed since the last check. */
        INTERVAL,

        /** Never checked again, once in the cache. */
        NEVER
    }

    static final UpdatePolicy DEFAULT = new UpdatePolicy(Kind.DAILY, null);

    /**
     * Parses <code>always</code>, <code>daily</code>, <code>never</code> or <code>interval:N</code> (N in minutes).
     * Returns {@link #DEFAULT} for <code>null</code> or blank.
     */
    static UpdatePolicy parse(String value, String propertyName) {
        if (value == null || value.isBlank()) {
            return DEFAULT;
        }
        String normalized = value.trim().toLowerCase();
        switch (normalized) {
            case "always": return new UpdatePolicy(Kind.ALWAYS, null);
            case "daily": return DEFAULT;
            case "never": return new UpdatePolicy(Kind.NEVER, null);
            default:
        }
        if (normalized.startsWith("interval:")) {
            try {
                long minutes = Long.parseLong(normalized.substring("interval:".length()).trim());
                if (minutes >= 0) {
                    return new UpdatePolicy(Kind.INTERVAL, Duration.ofMinutes(minutes));
                }
            } catch (NumberFormatException e) {
                // reported below
            }
        }
        throw new IllegalArgumentException("Invalid value '" + value + "' for property " + propertyName
                + ". Expected 'always', 'daily', 'never' or 'interval:N', N being minutes.");
    }

    /**
     * Returns <code>true</code> if content last checked at <code>lastChecked</code> must be checked again.
     *
     * @param lastChecked the time of the last check, or <code>null</code> if never checked
     */
    boolean isCheckDue(Instant lastChecked, Instant now) {
        if (lastChecked == null) {
            return true;
        }
        return switch (kind) {
            case ALWAYS -> true;
            case NEVER -> false;
            case INTERVAL -> !lastChecked.plus(interval).isAfter(now);
            case DAILY -> {
                // As Maven: checked before today's midnight, in the local time zone
                Instant midnight = LocalDate.ofInstant(now, ZoneId.systemDefault())
                        .atStartOfDay(ZoneId.systemDefault()).toInstant();
                yield lastChecked.isBefore(midnight);
            }
        };
    }

}

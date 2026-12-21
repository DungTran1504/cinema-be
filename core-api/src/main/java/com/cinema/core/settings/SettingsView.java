package com.cinema.core.settings;

public record SettingsView(String logoUrl, String brandColor, Integer holdMinutes, Integer maxSeatsPerHold,
                           Boolean onlineSalesEnabled) {
}

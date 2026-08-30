package com.nexos.apps;

import java.util.List;

/**
 * The display-friendly part of a catalog entry — what the App Store grid shows.
 * Fetched from the remote registry's index.json (or the bundled fallback).
 *
 * @param id        stable identifier, e.g. "jellyfin"
 * @param name      display name, e.g. "Jellyfin"
 * @param description short tagline shown on the card
 * @param category  e.g. "Media", "Networking", "Dev Tools"
 * @param icon      URL to the app's icon image
 * @param version   latest available version tag
 * @param author    e.g. "Jellyfin Project"
 * @param website   e.g. "https://jellyfin.org"
 */
public record CatalogEntry(
        String id,
        String name,
        String description,
        String category,
        String icon,
        String version,
        String author,
        String website
) {}

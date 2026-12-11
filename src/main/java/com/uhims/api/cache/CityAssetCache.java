package com.uhims.api.cache;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory cache for static city-scale assets (ward GeoJSON, config, small JS/CSS/fonts).
 *
 * <p>Assets are read from the classpath once and served with {@code Cache-Control} and {@code ETag}
 * headers so the map loads instantaneously on repeat requests without re-reading the classpath or
 * recomputing digests.
 */
public class CityAssetCache {
  private static final int MAX_ENTRIES = 256;
  private final Gson gson = new Gson();
  private final Map<String, CachedAsset> assets = new ConcurrentHashMap<>();
  private final LinkedHashMap<String, CachedAsset> order = new LinkedHashMap<>(16, 0.75f, true);

  public Optional<byte[]> get(String resource) {
    CachedAsset asset = assets.get(resource);
    return asset == null ? Optional.empty() : Optional.of(asset.bytes);
  }

  public Optional<String> etag(String resource) {
    CachedAsset asset = assets.get(resource);
    return asset == null ? Optional.empty() : Optional.of(asset.etag);
  }

  /** Loads and caches a classpath resource (e.g. /map/city-scale-config.js). */
  public void load(String resource) {
    try (InputStream in =
        CityAssetCache.class.getResourceAsStream(
            resource.startsWith("/") ? resource : "/" + resource)) {
      if (in == null) return;
      byte[] bytes = in.readAllBytes();
      String etag = Integer.toHexString(java.util.Arrays.hashCode(bytes));
      CachedAsset asset = new CachedAsset(bytes, etag);
      if (assets.size() >= MAX_ENTRIES && !assets.containsKey(resource)) {
        String eldest = order.keySet().iterator().next();
        assets.remove(eldest);
        order.remove(eldest);
      }
      assets.put(resource, asset);
      order.put(resource, asset);
    } catch (IOException ignored) {
    }
  }

  /** Parses and caches a JSON resource, returning the parsed object or empty on failure. */
  public <T> Optional<T> getJson(String resource, Class<T> type) {
    return get(resource)
        .map(
            bytes -> {
              try {
                return gson.fromJson(new String(bytes, StandardCharsets.UTF_8), type);
              } catch (JsonSyntaxException e) {
                return null;
              }
            })
        .filter(java.util.Objects::nonNull);
  }

  public int size() {
    return assets.size();
  }

  private static final class CachedAsset {
    final byte[] bytes;
    final String etag;

    CachedAsset(byte[] bytes, String etag) {
      this.bytes = bytes;
      this.etag = etag;
    }
  }
}

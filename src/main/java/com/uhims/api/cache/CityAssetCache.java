package com.uhims.api.cache;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Thread-safe, bounded-by-application-assets in-memory cache for static city-scale assets. */
public class CityAssetCache {
  private static final Logger LOG = Logger.getLogger(CityAssetCache.class.getName());
  private final Gson gson = new Gson();
  private final Map<String, CachedAsset> assets = new ConcurrentHashMap<>();

  public Optional<byte[]> get(String resource) {
    CachedAsset asset = assets.get(resource);
    return asset == null ? Optional.empty() : Optional.of(asset.bytes);
  }

  public Optional<String> etag(String resource) {
    CachedAsset asset = assets.get(resource);
    return asset == null ? Optional.empty() : Optional.of(asset.etag);
  }

  /** Loads and caches a classpath resource. Missing resources are logged, not silently ignored. */
  public void load(String resource) {
    try (InputStream in =
        CityAssetCache.class.getResourceAsStream(
            resource.startsWith("/") ? resource : "/" + resource)) {
      if (in == null) {
        LOG.warning("Static asset is missing from the classpath: " + resource);
        return;
      }
      byte[] bytes = in.readAllBytes();
      String etag = Integer.toHexString(java.util.Arrays.hashCode(bytes));
      assets.put(resource, new CachedAsset(bytes, etag));
    } catch (IOException exception) {
      LOG.log(Level.WARNING, "Could not load static asset " + resource, exception);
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

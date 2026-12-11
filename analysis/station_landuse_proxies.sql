-- Provenance-preserving storage for derived station profile proxies.
-- Apply to the local PostGIS database only after the three locations exist in
-- public.locations with codes OA6984, OA6975, and OA6973.
-- These metrics are estimates and are deliberately kept outside locations:
-- vegetation, built-up, and road surfaces may overlap, while locations has a
-- legacy constraint requiring those percentages to sum to <= 100.

CREATE TABLE IF NOT EXISTS public.station_landuse_proxies (
    location_code        TEXT PRIMARY KEY
                         REFERENCES public.locations(code) ON DELETE CASCADE,
    buffer_radius_m      INTEGER NOT NULL CHECK (buffer_radius_m = 500),
    crs                  TEXT NOT NULL CHECK (crs = 'EPSG:32643'),
    vegetation_pct       NUMERIC(5,2) NOT NULL CHECK (vegetation_pct BETWEEN 0 AND 100),
    built_up_pct         NUMERIC(5,2) NOT NULL CHECK (built_up_pct BETWEEN 0 AND 100),
    road_coverage_pct    NUMERIC(5,2) CHECK (road_coverage_pct BETWEEN 0 AND 100),
    traffic_proxy_score  NUMERIC(5,2) CHECK (traffic_proxy_score BETWEEN 0 AND 100),
    traffic_proxy_type   TEXT NOT NULL DEFAULT 'osm_road_network_capacity_proxy',
    source_method        TEXT NOT NULL,
    landsat_scene_id     TEXT NOT NULL,
    landsat_date         DATE NOT NULL,
    ndvi_threshold       NUMERIC NOT NULL,
    ndbi_threshold       NUMERIC NOT NULL,
    oversample_factor    INTEGER NOT NULL,
    osm_snapshot         TIMESTAMPTZ,
    osm_road_segments    INTEGER,
    area_type_note       TEXT NOT NULL,
    is_estimated         BOOLEAN NOT NULL DEFAULT TRUE,
    computed_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);

COMMENT ON TABLE public.station_landuse_proxies IS
  'Derived 500 m Landsat/OSM station-context proxies; not field measurements.';
COMMENT ON COLUMN public.station_landuse_proxies.traffic_proxy_score IS
  'OSM road-class weighted centerline density scaled to the fixed 450 weighted-m/ha ceiling; not observed traffic.';

CREATE SCHEMA IF NOT EXISTS extensions;
CREATE EXTENSION IF NOT EXISTS postgis WITH SCHEMA extensions;
CREATE SCHEMA IF NOT EXISTS public;
SET search_path = public, extensions;

CREATE TYPE public.location_area_type AS ENUM (
  'Commercial', 'Residential', 'Industrial', 'IT Corridor', 'Green/Reference'
);
CREATE TYPE public.reading_time_slot AS ENUM ('Morning', 'Afternoon', 'Night');
CREATE TYPE public.reading_source AS ENUM ('Manual', 'Open-Meteo API', 'CSV');

CREATE TABLE public.users (
  user_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  username TEXT NOT NULL UNIQUE,
  password_hash TEXT NOT NULL,
  role TEXT NOT NULL CHECK (role IN ('admin', 'analyst')),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE public.locations (
  location_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  code TEXT NOT NULL UNIQUE,
  name TEXT NOT NULL,
  latitude NUMERIC(9,6) NOT NULL CHECK (latitude BETWEEN -90 AND 90),
  longitude NUMERIC(9,6) NOT NULL CHECK (longitude BETWEEN -180 AND 180),
  geom geography(Point,4326) NOT NULL,
  area_type public.location_area_type NOT NULL,
  is_reference BOOLEAN NOT NULL DEFAULT FALSE,
  vegetation_pct NUMERIC(5,2) NOT NULL CHECK (vegetation_pct BETWEEN 0 AND 100),
  built_up_pct NUMERIC(5,2) NOT NULL CHECK (built_up_pct BETWEEN 0 AND 100),
  road_coverage_pct NUMERIC(5,2) NOT NULL CHECK (road_coverage_pct BETWEEN 0 AND 100),
  traffic_density NUMERIC(5,2) NOT NULL CHECK (traffic_density BETWEEN 0 AND 100),
  CHECK (vegetation_pct + built_up_pct + road_coverage_pct <= 100)
);
CREATE OR REPLACE FUNCTION public.sync_location_geog() RETURNS trigger
LANGUAGE plpgsql SET search_path = public, extensions AS $$
BEGIN
  NEW.geom := ST_SetSRID(
    ST_MakePoint(NEW.longitude::double precision, NEW.latitude::double precision), 4326
  )::geography;
  RETURN NEW;
END $$;
CREATE TRIGGER locations_geog_sync BEFORE INSERT OR UPDATE OF latitude, longitude
ON public.locations FOR EACH ROW EXECUTE FUNCTION public.sync_location_geog();

CREATE TABLE public.temperature_readings (
  reading_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  location_id BIGINT NOT NULL REFERENCES public.locations(location_id) ON DELETE CASCADE,
  temperature_c DOUBLE PRECISION NOT NULL
    CHECK (temperature_c > '-Infinity'::float8 AND temperature_c < 'Infinity'::float8),
  recorded_at TIMESTAMPTZ NOT NULL,
  time_slot public.reading_time_slot NOT NULL,
  source public.reading_source NOT NULL
);
CREATE INDEX readings_location_time_idx
  ON public.temperature_readings(location_id, recorded_at);
CREATE TABLE public.analysis_reports (
  report_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  generated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  selected_date DATE NOT NULL,
  selected_slot public.reading_time_slot NOT NULL,
  reference_temp_c DOUBLE PRECISION,
  baseline_provenance TEXT NOT NULL,
  hottest_location_id BIGINT REFERENCES public.locations(location_id) ON DELETE SET NULL,
  hottest_location_name TEXT,
  max_uhi DOUBLE PRECISION,
  avg_city_temp DOUBLE PRECISION,
  site_coverage TEXT NOT NULL,
  notes TEXT
);

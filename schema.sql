CREATE SCHEMA IF NOT EXISTS extensions;
CREATE EXTENSION IF NOT EXISTS postgis WITH SCHEMA extensions;
CREATE SCHEMA IF NOT EXISTS public;
SET search_path = public, extensions;
DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_type WHERE typname='location_area_type') THEN CREATE TYPE public.location_area_type AS ENUM ('Commercial','Residential','Industrial','IT Corridor','Green/Reference'); END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_type WHERE typname='reading_time_slot') THEN CREATE TYPE public.reading_time_slot AS ENUM ('Morning','Afternoon','Night'); END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_type WHERE typname='reading_source') THEN CREATE TYPE public.reading_source AS ENUM ('Manual','Open-Meteo API','CSV','Seed','Synthetic'); END IF;
END $$;
CREATE TABLE IF NOT EXISTS public.users (user_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY, username TEXT NOT NULL UNIQUE, password_hash TEXT NOT NULL, role TEXT NOT NULL CHECK(role IN ('admin','analyst')), created_at TIMESTAMPTZ NOT NULL DEFAULT now());
CREATE TABLE IF NOT EXISTS public.locations (
 location_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY, code TEXT NOT NULL UNIQUE, name TEXT NOT NULL, latitude NUMERIC(9,6) NOT NULL CHECK(latitude BETWEEN -90 AND 90), longitude NUMERIC(9,6) NOT NULL CHECK(longitude BETWEEN -180 AND 180),
 geom geography(Point,4326) NOT NULL, area_type public.location_area_type NOT NULL, is_reference BOOLEAN NOT NULL DEFAULT FALSE,
 archived_at TIMESTAMPTZ,
 vegetation_pct NUMERIC(5,2) NOT NULL CHECK(vegetation_pct BETWEEN 0 AND 100), built_up_pct NUMERIC(5,2) NOT NULL CHECK(built_up_pct BETWEEN 0 AND 100), road_coverage_pct NUMERIC(5,2) NOT NULL CHECK(road_coverage_pct BETWEEN 0 AND 100), traffic_density NUMERIC(5,2) NOT NULL CHECK(traffic_density BETWEEN 0 AND 100),
 CONSTRAINT locations_land_use_pct_check CHECK(vegetation_pct+built_up_pct+road_coverage_pct<=100),
 CONSTRAINT locations_reference_area_type CHECK(is_reference = (area_type = 'Green/Reference')));
CREATE INDEX IF NOT EXISTS locations_geom_gist_idx ON public.locations USING GIST (geom);
CREATE TABLE IF NOT EXISTS public.audit_log (
 audit_log_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 entity_type TEXT NOT NULL,
 entity_id BIGINT NOT NULL,
 action TEXT NOT NULL CHECK (action IN ('CREATE','UPDATE','ARCHIVE')),
 occurred_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 row_data JSONB NOT NULL
);
CREATE INDEX IF NOT EXISTS audit_log_entity_idx ON public.audit_log(entity_type, entity_id, occurred_at);
CREATE OR REPLACE FUNCTION public.audit_location_change() RETURNS trigger
LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
DECLARE change_action TEXT;
BEGIN
  IF TG_OP = 'INSERT' THEN
    change_action := 'CREATE';
  ELSIF OLD.archived_at IS NULL AND NEW.archived_at IS NOT NULL THEN
    change_action := 'ARCHIVE';
  ELSE
    change_action := 'UPDATE';
  END IF;
  INSERT INTO public.audit_log(entity_type, entity_id, action, row_data)
  VALUES ('location', NEW.location_id, change_action, to_jsonb(NEW));
  RETURN NEW;
END $$;
DROP TRIGGER IF EXISTS locations_audit ON public.locations;
CREATE TRIGGER locations_audit AFTER INSERT OR UPDATE ON public.locations
FOR EACH ROW EXECUTE FUNCTION public.audit_location_change();
CREATE OR REPLACE FUNCTION public.reject_audit_log_mutation() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
  RAISE EXCEPTION 'audit_log is append-only';
END $$;
DROP TRIGGER IF EXISTS audit_log_append_only ON public.audit_log;
CREATE TRIGGER audit_log_append_only BEFORE UPDATE OR DELETE ON public.audit_log
FOR EACH ROW EXECUTE FUNCTION public.reject_audit_log_mutation();
CREATE OR REPLACE FUNCTION public.reject_location_unarchive() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
  IF OLD.archived_at IS NOT NULL AND NEW.archived_at IS NULL THEN
    RAISE EXCEPTION 'archived locations cannot be restored through this operation';
  END IF;
  RETURN NEW;
END $$;
DROP TRIGGER IF EXISTS locations_no_unarchive ON public.locations;
CREATE TRIGGER locations_no_unarchive BEFORE UPDATE OF archived_at ON public.locations
FOR EACH ROW EXECUTE FUNCTION public.reject_location_unarchive();
CREATE OR REPLACE FUNCTION public.reject_location_delete() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
  RAISE EXCEPTION 'locations cannot be deleted; set archived_at instead';
END $$;
DROP TRIGGER IF EXISTS locations_no_delete ON public.locations;
CREATE TRIGGER locations_no_delete BEFORE DELETE ON public.locations
FOR EACH ROW EXECUTE FUNCTION public.reject_location_delete();
CREATE OR REPLACE FUNCTION public.sync_location_geog() RETURNS trigger LANGUAGE plpgsql SET search_path = public, extensions AS $$ BEGIN NEW.geom := ST_SetSRID(ST_MakePoint(NEW.longitude::double precision,NEW.latitude::double precision),4326)::geography; RETURN NEW; END $$;
DROP TRIGGER IF EXISTS locations_geog_sync ON public.locations;
CREATE TRIGGER locations_geog_sync BEFORE INSERT OR UPDATE OF latitude,longitude ON public.locations FOR EACH ROW EXECUTE FUNCTION public.sync_location_geog();
CREATE TABLE IF NOT EXISTS public.temperature_readings (reading_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY, location_id BIGINT NOT NULL REFERENCES public.locations(location_id) ON DELETE RESTRICT, temperature_c DOUBLE PRECISION NOT NULL CONSTRAINT temperature_readings_plausible_c CHECK(temperature_c BETWEEN -10 AND 60), recorded_at TIMESTAMPTZ NOT NULL, time_slot public.reading_time_slot NOT NULL, source public.reading_source NOT NULL, model_grid_cell TEXT);
CREATE INDEX IF NOT EXISTS readings_location_time_idx ON public.temperature_readings(location_id,recorded_at);
CREATE UNIQUE INDEX IF NOT EXISTS readings_loc_time_uq ON public.temperature_readings(location_id,recorded_at);
CREATE TABLE IF NOT EXISTS public.analysis_reports (report_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY, generated_at TIMESTAMPTZ NOT NULL DEFAULT now(), selected_date DATE NOT NULL, selected_slot public.reading_time_slot NOT NULL, reference_temp_c DOUBLE PRECISION, baseline_provenance TEXT NOT NULL, hottest_location_id BIGINT REFERENCES public.locations(location_id) ON DELETE SET NULL, hottest_location_name TEXT, max_uhi DOUBLE PRECISION, avg_city_temp DOUBLE PRECISION, site_coverage TEXT NOT NULL, notes TEXT);

CREATE OR REPLACE FUNCTION public.reject_future_temperature_reading() RETURNS trigger
LANGUAGE plpgsql SET search_path = public AS $$
BEGIN
  IF NEW.recorded_at > now() THEN
    RAISE EXCEPTION 'recorded_at cannot be in the future';
  END IF;
  RETURN NEW;
END $$;
DROP TRIGGER IF EXISTS temperature_readings_no_future ON public.temperature_readings;
CREATE TRIGGER temperature_readings_no_future BEFORE INSERT OR UPDATE OF recorded_at
ON public.temperature_readings FOR EACH ROW EXECUTE FUNCTION public.reject_future_temperature_reading();

ALTER TABLE public.users ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.locations ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.temperature_readings ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.analysis_reports ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.audit_log ENABLE ROW LEVEL SECURITY;

-- Run once against the target database after reviewing any existing rows that violate the rules.
-- NOT VALID preserves legacy rows while enforcing the constraints on new or changed rows.
DO $$ BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM pg_constraint
    WHERE conrelid = 'public.temperature_readings'::regclass
      AND conname = 'temperature_readings_plausible_c'
  ) THEN
    ALTER TABLE public.temperature_readings
      ADD CONSTRAINT temperature_readings_plausible_c
      CHECK (temperature_c BETWEEN -10 AND 60) NOT VALID;
  END IF;
  IF NOT EXISTS (
    SELECT 1 FROM pg_constraint
    WHERE conrelid = 'public.locations'::regclass
      AND conname = 'locations_reference_area_type'
  ) THEN
    ALTER TABLE public.locations
      ADD CONSTRAINT locations_reference_area_type
      CHECK (is_reference = (area_type = 'Green/Reference')) NOT VALID;
  END IF;
END $$;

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

-- No policies means the Supabase Data API roles cannot access these tables.
ALTER TABLE public.users ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.locations ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.temperature_readings ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.analysis_reports ENABLE ROW LEVEL SECURITY;

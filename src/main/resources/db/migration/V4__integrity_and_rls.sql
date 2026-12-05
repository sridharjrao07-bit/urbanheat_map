ALTER TABLE public.temperature_readings
  ADD CONSTRAINT temperature_readings_plausible_c
  CHECK (temperature_c BETWEEN -10 AND 60) NOT VALID;
ALTER TABLE public.locations
  ADD CONSTRAINT locations_reference_area_type
  CHECK (is_reference = (area_type = 'Green/Reference')) NOT VALID;

CREATE FUNCTION public.reject_future_temperature_reading() RETURNS trigger
LANGUAGE plpgsql SET search_path = public AS $$
BEGIN
  IF NEW.recorded_at > now() THEN
    RAISE EXCEPTION 'recorded_at cannot be in the future';
  END IF;
  RETURN NEW;
END $$;
CREATE TRIGGER temperature_readings_no_future
BEFORE INSERT OR UPDATE OF recorded_at ON public.temperature_readings
FOR EACH ROW EXECUTE FUNCTION public.reject_future_temperature_reading();

ALTER TABLE public.users ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.locations ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.temperature_readings ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.analysis_reports ENABLE ROW LEVEL SECURITY;

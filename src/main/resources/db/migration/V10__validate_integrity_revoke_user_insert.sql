-- Fail with an actionable message before PostgreSQL validates the historical rows.
DO $$
BEGIN
  IF EXISTS (
    SELECT 1 FROM public.temperature_readings
    WHERE temperature_c IS NULL OR temperature_c NOT BETWEEN -10 AND 60
  ) THEN
    RAISE EXCEPTION 'V10 blocked: resolve temperature_readings outside -10..60 C before retrying';
  END IF;

  IF EXISTS (
    SELECT 1 FROM public.locations
    WHERE is_reference IS DISTINCT FROM (area_type = 'Green/Reference')
  ) THEN
    RAISE EXCEPTION 'V10 blocked: resolve locations whose reference flag conflicts with area_type before retrying';
  END IF;
END $$;

ALTER TABLE public.temperature_readings
  VALIDATE CONSTRAINT temperature_readings_plausible_c;
ALTER TABLE public.locations
  VALIDATE CONSTRAINT locations_reference_area_type;

REVOKE INSERT ON TABLE public.users FROM ${desktopRole};

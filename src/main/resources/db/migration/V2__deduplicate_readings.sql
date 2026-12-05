DO $$
BEGIN
  IF EXISTS (
    SELECT 1 FROM public.temperature_readings
    GROUP BY location_id, recorded_at HAVING count(*) > 1
  ) THEN
    RAISE EXCEPTION 'Duplicate location/time readings exist. Review duplicate groups before migration.';
  END IF;
END $$;

CREATE UNIQUE INDEX readings_loc_time_uq
  ON public.temperature_readings(location_id, recorded_at);

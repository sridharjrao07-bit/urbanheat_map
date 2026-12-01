-- Run this once on an existing database before deploying the upsert-enabled app.
-- The migration fails with a useful message rather than silently deleting observations.
DO $$
BEGIN
  IF EXISTS (
    SELECT 1 FROM public.temperature_readings
    GROUP BY location_id, recorded_at HAVING count(*) > 1
  ) THEN
    RAISE EXCEPTION 'Duplicate location/time readings exist. Review the duplicate groups before applying this migration.';
  END IF;
END $$;

CREATE UNIQUE INDEX IF NOT EXISTS readings_loc_time_uq
  ON public.temperature_readings(location_id, recorded_at);

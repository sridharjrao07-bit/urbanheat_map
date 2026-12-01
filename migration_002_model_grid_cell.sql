-- Adds optional Open-Meteo grid provenance to readings.
ALTER TABLE public.temperature_readings
  ADD COLUMN IF NOT EXISTS model_grid_cell TEXT;

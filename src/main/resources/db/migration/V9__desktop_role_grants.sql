GRANT USAGE ON SCHEMA public, extensions TO ${desktopRole};
GRANT SELECT, INSERT ON public.users TO ${desktopRole};
GRANT SELECT, INSERT, UPDATE ON public.locations TO ${desktopRole};
GRANT SELECT, INSERT ON public.temperature_readings, public.analysis_reports TO ${desktopRole};
GRANT USAGE ON TYPE public.location_area_type, public.reading_time_slot, public.reading_source
  TO ${desktopRole};
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO ${desktopRole};

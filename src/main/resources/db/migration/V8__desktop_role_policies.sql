-- Flyway placeholder desktopRole must be an existing, trusted desktop database role.
CREATE POLICY uhims_desktop_users_select ON public.users
  FOR SELECT TO ${desktopRole} USING (true);
CREATE POLICY uhims_desktop_users_insert ON public.users
  FOR INSERT TO ${desktopRole} WITH CHECK (true);
CREATE POLICY uhims_desktop_locations_select ON public.locations
  FOR SELECT TO ${desktopRole} USING (true);
CREATE POLICY uhims_desktop_locations_insert ON public.locations
  FOR INSERT TO ${desktopRole} WITH CHECK (true);
CREATE POLICY uhims_desktop_locations_update ON public.locations
  FOR UPDATE TO ${desktopRole} USING (true) WITH CHECK (true);
CREATE POLICY uhims_desktop_readings_select ON public.temperature_readings
  FOR SELECT TO ${desktopRole} USING (true);
CREATE POLICY uhims_desktop_readings_insert ON public.temperature_readings
  FOR INSERT TO ${desktopRole} WITH CHECK (true);
CREATE POLICY uhims_desktop_reports_select ON public.analysis_reports
  FOR SELECT TO ${desktopRole} USING (true);
CREATE POLICY uhims_desktop_reports_insert ON public.analysis_reports
  FOR INSERT TO ${desktopRole} WITH CHECK (true);

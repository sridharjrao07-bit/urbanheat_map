ALTER TABLE public.locations ADD COLUMN IF NOT EXISTS archived_at TIMESTAMPTZ;
ALTER TABLE public.temperature_readings
  DROP CONSTRAINT IF EXISTS temperature_readings_location_id_fkey;
ALTER TABLE public.temperature_readings
  ADD CONSTRAINT temperature_readings_location_id_fkey
  FOREIGN KEY (location_id) REFERENCES public.locations(location_id) ON DELETE RESTRICT;

CREATE TABLE IF NOT EXISTS public.audit_log (
  audit_log_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  entity_type TEXT NOT NULL,
  entity_id BIGINT NOT NULL,
  action TEXT NOT NULL CHECK (action IN ('CREATE', 'UPDATE', 'ARCHIVE')),
  occurred_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  row_data JSONB NOT NULL
);
CREATE INDEX IF NOT EXISTS audit_log_entity_idx
  ON public.audit_log(entity_type, entity_id, occurred_at);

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

ALTER TABLE public.audit_log ENABLE ROW LEVEL SECURITY;

CREATE INDEX locations_geom_gist_idx ON public.locations USING GIST (geom);

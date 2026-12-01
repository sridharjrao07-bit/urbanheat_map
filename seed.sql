-- Illustrative sample only; these are not measured field data. Sample date: 2025-08-15 (Asia/Kolkata).
INSERT INTO public.locations(code,name,latitude,longitude,area_type,is_reference,vegetation_pct,built_up_pct,road_coverage_pct,traffic_density) VALUES
('LOC001','Cubbon Park',12.9763,77.5929,'Green/Reference',TRUE,72,8,5,18),
('LOC002','Lalbagh',12.9507,77.5848,'Green/Reference',TRUE,68,10,6,22),
('LOC003','Majestic',12.9767,77.5713,'Commercial',FALSE,8,60,24,92),
('LOC004','Commercial Street',12.9831,77.6090,'Commercial',FALSE,10,63,20,82),
('LOC005','Whitefield',12.9698,77.7500,'IT Corridor',FALSE,16,56,18,76),
('LOC006','Electronic City',12.8452,77.6602,'IT Corridor',FALSE,19,54,17,72),
('LOC007','Jayanagar',12.9250,77.5838,'Residential',FALSE,28,43,15,54),
('LOC008','Koramangala',12.9352,77.6245,'Residential',FALSE,18,57,18,70),
('LOC009','Peenya Industrial Area',13.0329,77.5273,'Industrial',FALSE,12,61,20,78),
('LOC010','Hebbal',13.0358,77.5970,'Residential',FALSE,31,41,14,48)
ON CONFLICT(code) DO NOTHING;
WITH sample(code,temp,local_time,slot) AS (VALUES
('LOC001',25.4,'2025-08-15 08:00:00+05:30','Morning'),('LOC002',25.7,'2025-08-15 08:00:00+05:30','Morning'),('LOC003',28.4,'2025-08-15 08:00:00+05:30','Morning'),('LOC004',28.0,'2025-08-15 08:00:00+05:30','Morning'),('LOC005',27.6,'2025-08-15 08:00:00+05:30','Morning'),('LOC006',27.9,'2025-08-15 08:00:00+05:30','Morning'),('LOC007',26.8,'2025-08-15 08:00:00+05:30','Morning'),('LOC008',27.5,'2025-08-15 08:00:00+05:30','Morning'),('LOC009',28.3,'2025-08-15 08:00:00+05:30','Morning'),('LOC010',26.6,'2025-08-15 08:00:00+05:30','Morning'),
('LOC001',29.0,'2025-08-15 14:00:00+05:30','Afternoon'),('LOC002',29.3,'2025-08-15 14:00:00+05:30','Afternoon'),('LOC003',34.2,'2025-08-15 14:00:00+05:30','Afternoon'),('LOC004',33.9,'2025-08-15 14:00:00+05:30','Afternoon'),('LOC005',33.5,'2025-08-15 14:00:00+05:30','Afternoon'),('LOC006',33.8,'2025-08-15 14:00:00+05:30','Afternoon'),('LOC007',31.8,'2025-08-15 14:00:00+05:30','Afternoon'),('LOC008',32.7,'2025-08-15 14:00:00+05:30','Afternoon'),('LOC009',34.0,'2025-08-15 14:00:00+05:30','Afternoon'),('LOC010',31.5,'2025-08-15 14:00:00+05:30','Afternoon'),
('LOC001',26.0,'2025-08-15 20:00:00+05:30','Night'),('LOC002',26.2,'2025-08-15 20:00:00+05:30','Night'),('LOC003',29.5,'2025-08-15 20:00:00+05:30','Night'),('LOC004',29.2,'2025-08-15 20:00:00+05:30','Night'),('LOC005',29.0,'2025-08-15 20:00:00+05:30','Night'),('LOC006',29.1,'2025-08-15 20:00:00+05:30','Night'),('LOC007',27.8,'2025-08-15 20:00:00+05:30','Night'),('LOC008',28.5,'2025-08-15 20:00:00+05:30','Night'),('LOC009',29.6,'2025-08-15 20:00:00+05:30','Night'),('LOC010',27.5,'2025-08-15 20:00:00+05:30','Night'))
INSERT INTO public.temperature_readings(location_id,temperature_c,recorded_at,time_slot,source)
SELECT l.location_id,s.temp,s.local_time::timestamptz,s.slot::public.reading_time_slot,'CSV'::public.reading_source FROM sample s JOIN public.locations l USING(code)
WHERE NOT EXISTS(SELECT 1 FROM public.temperature_readings r WHERE r.location_id=l.location_id AND r.recorded_at=s.local_time::timestamptz AND r.source='CSV');

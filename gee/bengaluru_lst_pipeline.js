// GOOGLE EARTH ENGINE SETUP — analyst must fill and verify these values.
// boundaryAsset: 'projects/REPLACE_WITH_PROJECT/assets/bengaluru_boundary'
// sitesAsset:    'projects/REPLACE_WITH_PROJECT/assets/uhims_sites'
// Date window:   'YYYY-MM-DD' through (exclusive) 'YYYY-MM-DD'
// Cloud threshold: 70% scene CLOUD_COVER (also QA_PIXEL cloud/shadow mask below)
// Export folder: 'Bengaluru_UHI' (Google Drive)
// Edit the values below before running. Export calls create Tasks in the Code
// Editor Tasks panel; the Code Editor API does not expose task IDs to this
// script, so record each ID from that panel after task creation.
// Google Earth Engine Code Editor script (JavaScript API).
// Exports standard USGS Collection 2 Level-2 LST (already emissivity/atmosphere
// corrected) plus spectral predictors. Do NOT reapply NDVI emissivity correction
// to ST_B10: that would double-correct the USGS surface-temperature product.

var boundaryAsset = 'projects/REPLACE_ME/assets/bengaluru_boundary';
var sitesAsset = 'projects/REPLACE_ME/assets/uhims_sites'; // CSV as EE table: site_id,name,area_type,longitude,latitude
var startDate = '2024-01-01'; // REPLACE with selected Landsat acquisition date/window
var endDate = '2024-01-02'; // exclusive; narrow to acquisition(s) matching sensors
var driveFolder = 'Bengaluru_UHI';
var cloudPercentMax = 70;
var pixelTrainingCount = 12000;
var scale = 30;

var boundary = ee.FeatureCollection(boundaryAsset).geometry();
// Build point geometry from coordinate fields so an ordinary CSV table asset
// works even if Earth Engine did not automatically assign its geometry.
var sites = ee.FeatureCollection(sitesAsset).map(function(f) {
  var p = ee.Geometry.Point([ee.Number(f.get('longitude')), ee.Number(f.get('latitude'))]);
  return ee.Feature(p, f.toDictionary());
});
// Keep validation locations out of pixel fitting. Buffer is a modest guard
// against exact-footprint overlap; field validation remains a separate join.
var pixelTrainingRegion = boundary.difference(sites.geometry().buffer(100), 1);
var predictors = ['NDVI', 'NDBI', 'NDWI', 'albedo', 'built_intensity', 'SR_B2', 'SR_B3', 'SR_B4', 'SR_B5', 'SR_B6', 'SR_B7'];

function prep(image) {
  var qa = image.select('QA_PIXEL');
  var good = qa.bitwiseAnd(1 << 0).eq(0) // fill
    .and(qa.bitwiseAnd(1 << 1).eq(0)) // dilated cloud
    .and(qa.bitwiseAnd(1 << 2).eq(0)) // cirrus
    .and(qa.bitwiseAnd(1 << 3).eq(0)) // cloud
    .and(qa.bitwiseAnd(1 << 4).eq(0)) // cloud shadow
    .and(qa.bitwiseAnd(1 << 5).eq(0)) // snow
    .and(image.select('QA_RADSAT').eq(0));
  var sr = image.select(['SR_B2','SR_B3','SR_B4','SR_B5','SR_B6','SR_B7'])
    .multiply(0.0000275).add(-0.2);
  var blue = sr.select('SR_B2'), green = sr.select('SR_B3'), red = sr.select('SR_B4');
  var nir = sr.select('SR_B5'), swir1 = sr.select('SR_B6');
  var ndvi = nir.subtract(red).divide(nir.add(red)).rename('NDVI');
  var ndbi = swir1.subtract(nir).divide(swir1.add(nir)).rename('NDBI');
  var ndwi = green.subtract(nir).divide(green.add(nir)).rename('NDWI');
  // Liang broadband shortwave albedo approximation for Landsat OLI.
  var albedo = blue.multiply(0.356).add(red.multiply(0.130))
      .add(nir.multiply(0.373)).add(swir1.multiply(0.085))
      .add(image.select('SR_B7').multiply(0.072)).subtract(0.0018).rename('albedo');
  // Index contrast only; it is not a built-up area fraction.
  var built = ndbi.subtract(ndvi).rename('built_intensity');
  // USGS ST_B10 is Level-2 surface temperature, generated with the USGS
  // single-channel retrieval, ASTER GED emissivity and atmospheric profiles.
  var lstC = image.select('ST_B10').multiply(0.00341802).add(149.0)
    .subtract(273.15).rename('LST_C');
  var stUncertainty = image.select('ST_QA').multiply(0.01).rename('ST_uncertainty_K');
  var out = ee.Image.cat([lstC, ndvi, ndbi, ndwi, albedo, built,
      sr.rename(['SR_B2','SR_B3','SR_B4','SR_B5','SR_B6','SR_B7']), stUncertainty])
    .updateMask(good).clip(boundary)
    .copyProperties(image, ['system:time_start','LANDSAT_PRODUCT_ID','SPACECRAFT_ID','CLOUD_COVER']);
  return out;
}

var l8 = ee.ImageCollection('LANDSAT/LC08/C02/T1_L2');
var l9 = ee.ImageCollection('LANDSAT/LC09/C02/T1_L2');
var scenes = l8.merge(l9).filterBounds(boundary).filterDate(startDate, endDate)
  .filter(ee.Filter.lt('CLOUD_COVER', cloudPercentMax)).map(prep);
print('Usable scenes', scenes.size());
print('Scene identifiers', scenes.aggregate_array('LANDSAT_PRODUCT_ID'));
print('Export task descriptions (IDs are shown in the Tasks panel)', [
  'Bengaluru_Landsat_predictors', 'Bengaluru_Landsat_LST_C',
  'Bengaluru_pixel_training_samples', 'Bengaluru_site_validation_samples'
]);
var composite = scenes.median().clip(boundary).set({
  'period_start': startDate, 'period_end_exclusive': endDate,
  'scene_count': scenes.size(), 'lst_source': 'USGS Landsat Collection 2 Level-2 ST_B10'
});
Map.centerObject(boundary, 10);
Map.addLayer(composite.select('LST_C'), {min: 20, max: 45, palette: ['313695','74add1','ffffbf','f46d43','a50026']}, 'Landsat LST °C');
Map.addLayer(composite.select('NDVI'), {min: -0.2, max: 0.8, palette: ['8c510a','f6e8c3','01665e']}, 'NDVI');

Export.image.toDrive({image: composite.select(predictors.concat(['ST_uncertainty_K'])),
  description: 'Bengaluru_Landsat_predictors', folder: driveFolder,
  fileNamePrefix: 'bengaluru_predictors_30m', region: boundary, scale: scale,
  crs: 'EPSG:32643', maxPixels: 1e13, fileFormat: 'GeoTIFF'});
Export.image.toDrive({image: composite.select(['LST_C']), description: 'Bengaluru_Landsat_LST_C',
  folder: driveFolder, fileNamePrefix: 'bengaluru_lst_c', region: boundary, scale: scale,
  crs: 'EPSG:32643', maxPixels: 1e13, fileFormat: 'GeoTIFF'});

// Independent pixel-level labels for learning the within-scene spectral to LST
// relationship. Random samples are not ground truth; hold out whole spatial
// blocks in Python. Ground sensor sites stay out of fitting and tuning.
// Water is retained in the raw Landsat LST product for mapping, but excluded
// from RF fitting: NDWI > 0.3 is a conservative heuristic and must be reviewed.
var trainingImage = composite.select(predictors.concat(['LST_C']))
  .updateMask(composite.select('NDWI').lte(0.3));
var pixelSamples = trainingImage
  .sample({numPixels: pixelTrainingCount, region: pixelTrainingRegion, scale: scale,
    geometries: true, seed: 20261202, tileScale: 4, dropNulls: true});
pixelSamples = pixelSamples.map(function(f) {
  var xy = f.geometry().transform('EPSG:32643', 1).coordinates();
  return f.set({x_m: xy.get(0), y_m: xy.get(1),
    spatial_block: ee.Number(xy.get(0)).divide(5000).floor().format().cat('_')
      .cat(ee.Number(xy.get(1)).divide(5000).floor().format()),
    sample_role: 'pixel_training_only'});
});
Export.table.toDrive({collection: pixelSamples, description: 'Bengaluru_pixel_training_samples',
  folder: driveFolder, fileNamePrefix: 'bengaluru_pixel_training_samples', fileFormat: 'CSV'});

var siteSamples = composite.select(['LST_C'].concat(predictors)).sampleRegions({
  collection: sites, properties: ['site_id','name','area_type','is_reference'],
  scale: scale, geometries: true, tileScale: 4
}).map(function(f) {
  var ll = f.geometry().coordinates();
  return f.set({longitude: ll.get(0), latitude: ll.get(1)});
});
Export.table.toDrive({collection: siteSamples, description: 'Bengaluru_site_validation_samples',
  folder: driveFolder, fileNamePrefix: 'bengaluru_site_validation_samples', fileFormat: 'CSV'});

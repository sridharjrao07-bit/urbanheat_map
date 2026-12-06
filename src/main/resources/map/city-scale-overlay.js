/* Local Leaflet raster, ward-summary, and illustrative site overlays. */
window.initializeCityScaleOverlay = function initializeCityScaleOverlay(map) {
  const config = window.CITY_SCALE_CONFIG;
  if (!config) throw new Error('CITY_SCALE_CONFIG is required before initializing city-scale layers.');
  const modeled = L.imageOverlay(config.predictionUrl, config.bounds, {opacity: 0.85});
  const satellite = L.imageOverlay(config.satelliteUrl, config.bounds, {opacity: 0.85});
  const sites = L.featureGroup();
  (config.sites || []).forEach(site => {
    const marker = L.circleMarker([site.latitude, site.longitude], {
      radius: 6, color: '#102b2a', weight: 2, fillColor: '#20d4b3', fillOpacity: 1
    });
    const tip = document.createElement('span');
    const example = site.is_example === true;
    const hasMeasuredUhi = Number.isFinite(Number(site.measured_uhi_c));
    tip.textContent = example || !hasMeasuredUhi
      ? `${site.name} | Example location; no field measurement | Area type: ${site.area_type}`
      : `${site.name} | Measured UHI: ${Number(site.measured_uhi_c).toFixed(2)} °C | Area type: ${site.area_type}`;
    marker.bindTooltip(tip, {sticky: true});
    sites.addLayer(marker);
  });

  const wardFeatures = config.wards || {type: 'FeatureCollection', features: []};
  const wardLayer = L.geoJSON(wardFeatures, {
    style: feature => ({
      color: '#182b36', weight: 1, fillOpacity: 0.38,
      fillColor: Number.isFinite(Number(feature.properties.modeled_mean_lst_c))
        ? temperatureColor(Number(feature.properties.modeled_mean_lst_c)) : '#9aa5ab'
    }),
    onEachFeature: (feature, layer) => {
      const p = feature.properties;
      const label = document.createElement('span');
      label.textContent = `${p.KGISWardName || p.KGISWardNo || 'BBMP ward'} | Modeled mean LST: ${Number(p.modeled_mean_lst_c).toFixed(2)} °C | Satellite mean LST: ${Number(p.satellite_mean_lst_c).toFixed(2)} °C | Spatial summary, not field measurement`;
      layer.bindTooltip(label, {sticky: true});
    }
  });

  L.control.layers(null, {
    'Modeled LST (RF)': modeled,
    'Satellite LST': satellite,
    'Ward averages (single-scene spatial summaries)': wardLayer,
    'Example site coordinates (not field measurements)': sites
  }, {collapsed: false}).addTo(map);
  modeled.addTo(map);
  wardLayer.addTo(map);
  sites.addTo(map);

  const opacity = L.control({position: 'topright'});
  opacity.onAdd = () => {
    const label = L.DomUtil.create('label', 'uhi-opacity-control');
    label.style.cssText = 'display:block;background:white;padding:7px;font:12px system-ui';
    label.textContent = 'Raster opacity ';
    const slider = L.DomUtil.create('input', '', label);
    slider.type = 'range'; slider.min = '0'; slider.max = '100'; slider.value = '85';
    slider.setAttribute('aria-label', 'Raster opacity');
    L.DomEvent.disableClickPropagation(label);
    slider.addEventListener('input', () => {
      const value = Number(slider.value) / 100;
      modeled.setOpacity(value);
      satellite.setOpacity(value);
      wardLayer.setStyle({fillOpacity: value * 0.45});
    });
    return label;
  };
  opacity.addTo(map);

  const disclaimer = L.control({position: 'bottomleft'});
  disclaimer.onAdd = () => {
    const div = L.DomUtil.create('div', 'uhi-disclaimer');
    div.style.cssText = 'max-width:430px;background:#fff;padding:8px 10px;font:13px/1.4 system-ui;border:1px solid #777';
    div.textContent = 'Satellite-derived surface = spatial context. Example site coordinates are not field measurements. Not a substitute for field measurement.';
    return div;
  };
  disclaimer.addTo(map);

  const legend = L.control({position: 'bottomright'});
  legend.onAdd = () => {
    const div = L.DomUtil.create('div', 'uhi-legend');
    div.style.cssText = 'background:white;padding:8px;font:12px system-ui';
    div.innerHTML = '<div>LST (°C)</div><div style="width:170px;height:10px;background:linear-gradient(90deg,#313695,#74add1,#ffffbf,#f46d43,#a50026)"></div><div style="display:flex;justify-content:space-between"><span>20</span><span>45</span></div>';
    return div;
  };
  legend.addTo(map);
  return {modeled, satellite, sites, wardLayer};
};

function temperatureColor(value) {
  if (value < 25) return '#313695';
  if (value < 30) return '#74add1';
  if (value < 35) return '#ffffbf';
  if (value < 40) return '#f46d43';
  return '#a50026';
}

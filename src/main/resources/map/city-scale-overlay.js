/* Local-only Leaflet overlays. Configure window.CITY_SCALE_CONFIG before calling
 * initializeCityScaleOverlay(window.uhimsMap) from the JavaFX WebView bridge.
 * Bounds are [[south,west],[north,east]]. No network tiles are requested.
 */
window.initializeCityScaleOverlay = function initializeCityScaleOverlay(map) {
  const config = window.CITY_SCALE_CONFIG;
  if (!config) throw new Error('CITY_SCALE_CONFIG is required before initializing city-scale layers.');
  const modeled = L.imageOverlay(config.predictionUrl || 'prediction.png', config.bounds, {opacity: 0.85});
  const satellite = L.imageOverlay(config.satelliteUrl || 'bengaluru_lst_c.png', config.bounds, {opacity: 0.85});
  const sites = L.featureGroup();
  (config.sites || []).forEach(site => {
    const marker = L.circleMarker([site.latitude, site.longitude], {
      radius: 7, color: '#102b2a', weight: 2, fillColor: '#20d4b3', fillOpacity: 1
    });
    const tip = document.createElement('span');
    tip.textContent = `${site.name} | Measured UHI: ${Number(site.measured_uhi_c).toFixed(2)} °C | Area type: ${site.area_type}`;
    marker.bindTooltip(tip, {sticky: true});
    sites.addLayer(marker);
  });
  L.control.layers(null, {
    'Modeled LST (RF)': modeled,
    'Satellite LST': satellite,
    'Ground points (measured truth)': sites
  }, {collapsed: false}).addTo(map);
  modeled.addTo(map);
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
      modeled.setOpacity(Number(slider.value) / 100);
      satellite.setOpacity(Number(slider.value) / 100);
    });
    return label;
  };
  opacity.addTo(map);
  const disclaimer = L.control({position: 'bottomleft'});
  disclaimer.onAdd = () => {
    const div = L.DomUtil.create('div', 'uhi-disclaimer');
    div.style.cssText = 'max-width:430px;background:#fff;padding:8px 10px;font:13px/1.4 system-ui;border:1px solid #777';
    div.textContent = 'Satellite-derived surface = spatial context. Ground points = measured truth. Not a substitute for field measurement.';
    return div;
  };
  disclaimer.addTo(map);
  const legend = L.control({position: 'bottomright'});
  legend.onAdd = () => {
    const div = L.DomUtil.create('div', 'uhi-legend');
    div.style.cssText = 'background:white;padding:8px;font:12px system-ui';
    div.innerHTML = '<div>Surface temperature (°C)</div><div style="width:170px;height:10px;background:linear-gradient(90deg,#313695,#74add1,#ffffbf,#f46d43,#a50026)"></div><div style="display:flex;justify-content:space-between"><span>20</span><span>45</span></div>';
    return div;
  };
  legend.addTo(map);
  return {modeled, satellite, sites};
};

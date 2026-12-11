/* Local Leaflet raster, ward-summary, and illustrative site overlays. */
window.initializeCityScaleOverlay = function initializeCityScaleOverlay(map) {
  const config = window.CITY_SCALE_CONFIG;
  if (!config) throw new Error('CITY_SCALE_CONFIG is required before initializing city-scale layers.');
  const assetUrl = path => new URL(path, new URL('/map/city-scale-config.js', location.origin)).href;
  const modeled = L.imageOverlay(assetUrl(config.predictionUrl), config.bounds, {opacity: 0.85});
  const satellite = L.imageOverlay(assetUrl(config.satelliteUrl), config.bounds, {opacity: 0.85});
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
      color: 'rgba(232, 238, 241, 0.45)', weight: 0.8, fillOpacity: 0.38,
      fillColor: Number.isFinite(Number(feature.properties.modeled_mean_lst_c))
        ? temperatureColor(Number(feature.properties.modeled_mean_lst_c)) : '#9aa5ab'
    }),
    onEachFeature: (feature, layer) => {
      const p = feature.properties;
      const wardName = p.KGISWardName || p.KGISWardNo || 'BBMP ward';
      const label = document.createElement('span');
      label.textContent = `${wardName} | Modeled mean LST: ${Number(p.modeled_mean_lst_c).toFixed(2)} °C | Satellite mean LST: ${Number(p.satellite_mean_lst_c).toFixed(2)} °C | Spatial summary, not field measurement`;
      layer.bindTooltip(label, {sticky: true});
      layer.on({
        click: () => {
          if (window.uhimsBridge) window.uhimsBridge.wardHovered(wardName);
        },
        mouseover: () => {
          if (window.uhimsBridge) window.uhimsBridge.wardHovered(wardName);
        }
      });
    }
  });

  L.control.layers(null, {
    'Modeled LST (RF)': modeled,
    'Satellite LST': satellite,
    'Ward averages (single-scene spatial summaries)': wardLayer,
    'Example site coordinates (not field measurements)': sites
  }, {collapsed: window.innerWidth < 900}).addTo(map);
  modeled.addTo(map);
  wardLayer.addTo(map);
  sites.addTo(map);

  const opacity = L.control({position: 'topright'});
  opacity.onAdd = () => {
    const label = L.DomUtil.create('label', 'panel opacity-control');
    const head = L.DomUtil.create('span', 'opacity-head', label);
    const title = L.DomUtil.create('span', '', head);
    title.textContent = 'Raster opacity';
    const readout = L.DomUtil.create('span', 'opacity-value', head);
    readout.textContent = '85%';
    const slider = L.DomUtil.create('input', '', label);
    slider.type = 'range'; slider.min = '0'; slider.max = '100'; slider.value = '85';
    slider.setAttribute('aria-label', 'Raster opacity');
    L.DomEvent.disableClickPropagation(label);
    slider.addEventListener('input', () => {
      const value = Number(slider.value) / 100;
      readout.textContent = `${slider.value}%`;
      modeled.setOpacity(value);
      satellite.setOpacity(value);
      wardLayer.setStyle({fillOpacity: value * 0.45});
    });
    return label;
  };
  opacity.addTo(map);

  const disclaimer = L.control({position: 'bottomleft'});
  disclaimer.onAdd = () => {
    const div = L.DomUtil.create('div', 'panel disclaimer');
    const lead = document.createElement('strong');
    lead.textContent = 'Spatial context only. ';
    div.append(lead, 'Satellite-derived surface temperatures and example site coordinates are not field measurements.');
    return div;
  };
  disclaimer.addTo(map);

  const zones = [
    ['Low', '#3a9d5d'], ['Moderate', '#e0a800'], ['High', '#e8590c'],
    ['Very High', '#c92a2a'], ['Reference baseline', '#1c7ed6']
  ];
  const legend = L.control({position: 'bottomright'});
  legend.onAdd = () => {
    const div = L.DomUtil.create('div', 'panel legend');
    L.DomEvent.disableClickPropagation(div);
    div.innerHTML =
      '<p class="legend-title">Land surface temp (°C)</p>' +
      '<div class="lst-bar" aria-hidden="true"></div>' +
      '<div class="lst-ticks"><span>20</span><span>30</span><span>40</span><span>45+</span></div>';
    const zoneBlock = L.DomUtil.create('div', 'zone-legend', div);
    zoneBlock.innerHTML = '<div class="legend-divider"></div><p class="legend-title">Site heat zone</p>';
    const rows = L.DomUtil.create('div', 'legend-rows', zoneBlock);
    for (const [zone, color] of zones) {
      const row = L.DomUtil.create('div', 'legend-row', rows);
      const swatch = L.DomUtil.create('span', 'swatch', row);
      swatch.style.background = color;
      swatch.setAttribute('aria-hidden', 'true');
      row.append(zone);
    }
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

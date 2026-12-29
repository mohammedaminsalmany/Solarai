// Solar Web 6.8.0 — live weather (geocoding, 7-day forecast, hourly series, air quality)
window.Solar = window.Solar || {};

(function () {
  var W = {};

  function getJson(url, timeoutMs) {
    var ctrl = new AbortController();
    var to = setTimeout(function () { ctrl.abort(); }, timeoutMs || 16000);
    return fetch(url, { signal: ctrl.signal, headers: { 'Accept': 'application/json' } })
      .then(function (r) { if (!r.ok) throw new Error('HTTP ' + r.status); return r.json(); })
      .finally(function () { clearTimeout(to); });
  }

  W.geocode = async function (query) {
    var url = 'https://geocoding-api.open-meteo.com/v1/search?name=' + encodeURIComponent(query || '') + '&count=5&language=en&format=json';
    var j = await getJson(url, 12000);
    var list = Array.isArray(j.results) ? j.results : [];
    return list.map(function (r) {
      return { name: r.name, admin1: r.admin1 || '', country: r.country || '', lat: r.latitude, lon: r.longitude, timezone: r.timezone || '' };
    });
  };

  W.fetchForPlace = async function (place) {
    if (!place || place.lat == null) {
      var list = await W.geocode(place && place.place ? place.place : 'New York');
      if (!list.length) throw new Error('place-not-found');
      place = { place: list[0].name, admin: list[0].admin1, country: list[0].country, lat: list[0].lat, lon: list[0].lon };
    }
    var lat = Number(place.lat).toFixed(4), lon = Number(place.lon).toFixed(4);
    var forecastUrl = 'https://api.open-meteo.com/v1/forecast?latitude=' + lat + '&longitude=' + lon +
      '&current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day,precipitation,weather_code,pressure_msl,wind_speed_10m,wind_direction_10m,uv_index' +
      '&hourly=temperature_2m,precipitation_probability,weather_code,wind_speed_10m,wind_direction_10m,is_day' +
      '&daily=weather_code,temperature_2m_max,temperature_2m_min,sunrise,sunset,uv_index_max,precipitation_probability_max' +
      '&timezone=auto&forecast_days=7&wind_speed_unit=kmh';
    var airUrl = 'https://air-quality-api.open-meteo.com/v1/air-quality?latitude=' + lat + '&longitude=' + lon + '&current=us_aqi,pm2_5,pm10,european_aqi&timezone=auto';
    var res = await Promise.all([getJson(forecastUrl, 18000), getJson(airUrl, 12000).catch(function () { return null; })]);
    var snap = W.parseForecast(res[0], place);
    if (res[1]) snap.air = W.parseAir(res[1]);
    snap.fetchedAt = Date.now();
    snap.live = true;
    return snap;
  };

  function clockShort(iso) {
    // "2026-12-29T07:14" → "7:14 AM"
    var m = /T(\d{2}):(\d{2})/.exec(iso || '');
    if (!m) return '';
    var h = parseInt(m[1], 10), mi = parseInt(m[2], 10), ap = h >= 12 ? 'PM' : 'AM';
    h = h % 12; if (h === 0) h = 12;
    return h + ':' + Solar.U.pad2(mi) + ' ' + ap;
  }
  W.clockShort = clockShort;

  W.parseForecast = function (j, place) {
    var snap = {
      place: place.place || place.name || 'New York', admin: place.admin || place.admin1 || '', country: place.country || '',
      lat: place.lat, lon: place.lon, live: true, fetchedAt: Date.now(),
      current: { tempC: 0, feelsC: 0, humidity: 0, windKmh: 0, windDir: 0, precipMm: 0, uv: 0, code: 0, isDay: true, pressure: 0, localTime: '' },
      hours: [], days: [], air: null
    };
    var cur = j.current || {};
    snap.current = {
      tempC: cur.temperature_2m != null ? cur.temperature_2m : 0,
      feelsC: cur.apparent_temperature != null ? cur.apparent_temperature : 0,
      humidity: Math.round(cur.relative_humidity_2m || 0),
      windKmh: cur.wind_speed_10m || 0,
      windDir: Math.round(cur.wind_direction_10m || 0),
      precipMm: cur.precipitation || 0,
      uv: cur.uv_index || 0,
      code: Math.round(cur.weather_code || 0),
      isDay: cur.is_day == null ? true : cur.is_day > 0.5,
      pressure: cur.pressure_msl || 0,
      localTime: cur.time || ''
    };
    var h = j.hourly || {};
    var times = h.time || [];
    var nowHour = (snap.current.localTime || '').slice(0, 13);
    var start = 0;
    for (var i = 0; i < times.length; i++) { if (times[i].slice(0, 13) >= nowHour) { start = i; break; } }
    for (var k = start; k < times.length && snap.hours.length < 24; k++) {
      snap.hours.push({
        time: times[k], tempC: h.temperature_2m ? h.temperature_2m[k] : 0,
        precipProb: h.precipitation_probability ? (h.precipitation_probability[k] || 0) : 0,
        windKmh: h.wind_speed_10m ? (h.wind_speed_10m[k] || 0) : 0,
        windDir: Math.round(h.wind_direction_10m ? (h.wind_direction_10m[k] || 0) : 0),
        code: Math.round(h.weather_code ? (h.weather_code[k] || 0) : 0),
        isDay: h.is_day ? h.is_day[k] > 0.5 : true
      });
    }
    var d = j.daily || {};
    var days = d.time || [];
    for (var n = 0; n < days.length; n++) {
      snap.days.push({
        date: days[n], maxC: d.temperature_2m_max ? d.temperature_2m_max[n] : 0, minC: d.temperature_2m_min ? d.temperature_2m_min[n] : 0,
        code: Math.round(d.weather_code ? (d.weather_code[n] || 0) : 0),
        precipProb: d.precipitation_probability_max ? (d.precipitation_probability_max[n] || 0) : 0,
        uv: d.uv_index_max ? (d.uv_index_max[n] || 0) : 0,
        sunrise: d.sunrise && d.sunrise[n] ? clockShort(d.sunrise[n]) : '',
        sunset: d.sunset && d.sunset[n] ? clockShort(d.sunset[n]) : ''
      });
    }
    return snap;
  };

  W.parseAir = function (j) {
    var cur = j.current || {};
    var aqi = cur.us_aqi;
    if (aqi == null) return null;
    return { usAqi: Math.round(aqi), pm25: cur.pm2_5 != null ? cur.pm2_5 : 0, pm10: cur.pm10 != null ? cur.pm10 : 0, category: W.aqiCategory(aqi) };
  };

  W.aqiCategory = function (aqi) {
    if (aqi <= 50) return 'Good';
    if (aqi <= 100) return 'Moderate';
    if (aqi <= 150) return 'Unhealthy for sensitive groups';
    if (aqi <= 200) return 'Unhealthy';
    if (aqi <= 300) return 'Very unhealthy';
    return 'Hazardous';
  };

  W.tempText = function (c, unit) {
    if (c == null) return '—';
    var v = unit === 'C' ? c : c * 9 / 5 + 32;
    return Math.round(v) + '°';
  };
  W.tempUnitText = function (c, unit) {
    var v = unit === 'C' ? c : c * 9 / 5 + 32;
    return Math.round(v) + '°' + unit;
  };
  W.windText = function (kmh, unit) {
    return unit === 'C' ? Math.round(kmh) + ' km/h' : Math.round(kmh * 0.621371) + ' mph';
  };

  Solar.Weather = W;
})();

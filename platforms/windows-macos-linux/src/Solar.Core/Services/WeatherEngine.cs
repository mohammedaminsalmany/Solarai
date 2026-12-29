using System.Globalization;
using System.Text.Json;
using Solar.Core.Models;

namespace Solar.Core.Services;

public sealed class WeatherException : Exception
{
    public string Code { get; }
    public WeatherException(string code, string message) : base(message) { Code = code; }
}

public sealed record PlaceSuggestion(string Name, string Admin1, string Country, double Lat, double Lon, string Timezone);

/// <summary>Live Open-Meteo weather: geocoding, 7-day forecast, hourly strip and US AQI / PM2.5 / UV.</summary>
public sealed class WeatherEngine : IDisposable
{
    private readonly HttpClient _http;

    public WeatherEngine(HttpMessageHandler? handler = null)
    {
        _http = handler is null ? HttpUtil.CreateClient(TimeSpan.FromSeconds(8), TimeSpan.FromSeconds(20)) : new HttpClient(handler) { Timeout = TimeSpan.FromSeconds(20) };
    }

    public static readonly string[] SuggestedPlaces = { "New York", "Tehran", "London", "Tokyo", "Los Angeles", "Paris", "Dubai", "Toronto" };

    public async Task<List<PlaceSuggestion>> GeocodeAsync(string query, CancellationToken ct = default)
    {
        var url = "https://geocoding-api.open-meteo.com/v1/search?name=" + Uri.EscapeDataString(query ?? "") + "&count=5&language=en&format=json";
        using var res = await _http.GetAsync(url, ct);
        if (!res.IsSuccessStatusCode) throw new WeatherException("geocode-failed", $"Geocoding returned {(int)res.StatusCode}.");
        var json = await res.Content.ReadAsStringAsync(ct);
        return ParseGeocode(json);
    }

    public async Task<WeatherSnapshot> GetAsync(string placeName, CancellationToken ct = default)
    {
        var places = await GeocodeAsync(placeName, ct);
        if (places.Count == 0) throw new WeatherException("place-not-found", $"I couldn't find “{placeName}”.");
        var p = places[0];
        var forecastUrl = "https://api.open-meteo.com/v1/forecast?latitude=" + p.Lat.ToString("0.####", CultureInfo.InvariantCulture) +
                          "&longitude=" + p.Lon.ToString("0.####", CultureInfo.InvariantCulture) +
                          "&current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day,precipitation,weather_code,pressure_msl,wind_speed_10m,wind_direction_10m,uv_index" +
                          "&hourly=temperature_2m,precipitation_probability,weather_code,wind_speed_10m,wind_direction_10m,is_day" +
                          "&daily=weather_code,temperature_2m_max,temperature_2m_min,sunrise,sunset,uv_index_max,precipitation_probability_max" +
                          "&timezone=auto&forecast_days=7&wind_speed_unit=kmh";
        using var fRes = await _http.GetAsync(forecastUrl, ct);
        if (!fRes.IsSuccessStatusCode) throw new WeatherException("forecast-failed", $"Open-Meteo returned {(int)fRes.StatusCode}.");
        var snapshot = ParseForecast(await fRes.Content.ReadAsStringAsync(ct), p);

        try
        {
            var airUrl = "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=" + p.Lat.ToString("0.####", CultureInfo.InvariantCulture) +
                         "&longitude=" + p.Lon.ToString("0.####", CultureInfo.InvariantCulture) +
                         "&current=us_aqi,pm2_5,pm10,european_aqi&timezone=auto";
            using var aRes = await _http.GetAsync(airUrl, ct);
            if (aRes.IsSuccessStatusCode) snapshot.Air = ParseAir(await aRes.Content.ReadAsStringAsync(ct));
        }
        catch (Exception) { /* air quality is optional */ }

        snapshot.FetchedAt = DateTime.Now;
        snapshot.Live = true;
        return snapshot;
    }

    /* ------------------------------------------------------------------ parsers */

    public static List<PlaceSuggestion> ParseGeocode(string json)
    {
        var list = new List<PlaceSuggestion>();
        try
        {
            using var doc = JsonDocument.Parse(json);
            if (!doc.RootElement.TryGetProperty("results", out var results) || results.ValueKind != JsonValueKind.Array) return list;
            foreach (var r in results.EnumerateArray())
            {
                var name = Str(r, "name");
                if (name.Length == 0) continue;
                list.Add(new PlaceSuggestion(
                    name,
                    Str(r, "admin1"),
                    Str(r, "country"),
                    Num(r, "latitude"),
                    Num(r, "longitude"),
                    Str(r, "timezone")));
            }
        }
        catch (JsonException) { }
        return list;
    }

    public static WeatherSnapshot ParseForecast(string json, PlaceSuggestion place)
    {
        using var doc = JsonDocument.Parse(json);
        var root = doc.RootElement;
        var snap = new WeatherSnapshot
        {
            PlaceName = place.Name,
            Admin = place.Admin1,
            Country = place.Country,
            Lat = place.Lat,
            Lon = place.Lon,
        };

        if (root.TryGetProperty("current", out var cur) && cur.ValueKind == JsonValueKind.Object)
        {
            snap.Current = new WeatherCurrent
            {
                TempC = Num(cur, "temperature_2m"),
                FeelsC = Num(cur, "apparent_temperature"),
                Humidity = (int)Math.Round(Num(cur, "relative_humidity_2m")),
                WindKmh = Num(cur, "wind_speed_10m"),
                WindDir = (int)Math.Round(Num(cur, "wind_direction_10m")),
                PrecipMm = Num(cur, "precipitation"),
                Uv = Num(cur, "uv_index"),
                WeatherCode = (int)Math.Round(Num(cur, "weather_code")),
                IsDay = Num(cur, "is_day") > 0.5,
                PressureHpa = Num(cur, "pressure_msl"),
                LocalTime = ParseTime(Str(cur, "time")),
            };
        }

        if (root.TryGetProperty("hourly", out var hourly) && hourly.ValueKind == JsonValueKind.Object)
        {
            var times = StrArray(hourly, "time");
            var temps = NumArray(hourly, "temperature_2m");
            var probs = NumArray(hourly, "precipitation_probability");
            var codes = NumArray(hourly, "weather_code");
            var winds = NumArray(hourly, "wind_speed_10m");
            var dirs = NumArray(hourly, "wind_direction_10m");
            var isDay = NumArray(hourly, "is_day");
            var nowHour = snap.Current.LocalTime;
            int start = 0;
            for (int i = 0; i < times.Count; i++)
            {
                if (ParseTime(times[i]) >= new DateTime(nowHour.Year, nowHour.Month, nowHour.Day, nowHour.Hour, 0, 0)) { start = i; break; }
            }
            for (int i = start; i < times.Count && snap.Hours.Count < 24; i++)
            {
                snap.Hours.Add(new HourlyPoint
                {
                    Time = ParseTime(times[i]),
                    TempC = At(temps, i),
                    PrecipProb = At(probs, i),
                    WindKmh = At(winds, i),
                    WindDir = (int)Math.Round(At(dirs, i)),
                    Code = (int)Math.Round(At(codes, i)),
                    // 6.1.0 — fixed the is_day expression (was always false when the array was absent):
                    // trust the API flag when present, otherwise assume daytime.
                    IsDay = i < isDay.Count ? At(isDay, i) > 0.5 : true,
                });
            }
        }

        if (root.TryGetProperty("daily", out var daily) && daily.ValueKind == JsonValueKind.Object)
        {
            var times = StrArray(daily, "time");
            var maxs = NumArray(daily, "temperature_2m_max");
            var mins = NumArray(daily, "temperature_2m_min");
            var codes = NumArray(daily, "weather_code");
            var probs = NumArray(daily, "precipitation_probability_max");
            var uvs = NumArray(daily, "uv_index_max");
            var sunrises = StrArray(daily, "sunrise");
            var sunsets = StrArray(daily, "sunset");
            for (int i = 0; i < times.Count; i++)
            {
                snap.Days.Add(new DailyPoint
                {
                    Date = ParseTime(times[i]),
                    MaxC = At(maxs, i),
                    MinC = At(mins, i),
                    Code = (int)Math.Round(At(codes, i)),
                    PrecipProb = At(probs, i),
                    Uv = At(uvs, i),
                    Sunrise = i < sunrises.Count ? ShortClock(sunrises[i]) : "",
                    Sunset = i < sunsets.Count ? ShortClock(sunsets[i]) : "",
                });
            }
        }
        return snap;
    }

    public static AirQuality? ParseAir(string json)
    {
        try
        {
            using var doc = JsonDocument.Parse(json);
            if (!doc.RootElement.TryGetProperty("current", out var cur)) return null;
            var aqi = Num(cur, "us_aqi");
            var air = new AirQuality
            {
                UsAqi = aqi,
                Pm25 = Num(cur, "pm2_5"),
                Pm10 = Num(cur, "pm10"),
                EuropeanAqi = cur.TryGetProperty("european_aqi", out var eu) && eu.ValueKind == JsonValueKind.Number ? eu.GetDouble() : null,
            };
            air.Category = AqiCategory(air.UsAqi);
            return air;
        }
        catch (JsonException)
        {
            return null;
        }
    }

    /* ------------------------------------------------------------------ WMO codes & helpers */

    public static (string Label, string Glyph) DescribeCode(int code, bool isDay = true)
    {
        return code switch
        {
            0 => ("Clear sky", isDay ? "sun" : "moon"),
            1 => ("Mainly clear", isDay ? "sun" : "moon"),
            2 => ("Partly cloudy", "partly"),
            3 => ("Overcast", "cloud"),
            45 or 48 => ("Fog", "fog"),
            51 or 53 or 55 => ("Drizzle", "drizzle"),
            56 or 57 => ("Freezing drizzle", "drizzle"),
            61 or 66 => ("Light rain", "rain"),
            63 or 67 => ("Rain", "rain"),
            65 => ("Heavy rain", "rain"),
            71 or 73 or 75 or 77 => ("Snow", "snow"),
            80 or 81 => ("Rain showers", "rain"),
            82 => ("Heavy rain showers", "rain"),
            85 or 86 => ("Snow showers", "snow"),
            95 => ("Thunderstorm", "storm"),
            96 or 99 => ("Thunderstorm with hail", "storm"),
            _ => ("Cloudy", "cloud"),
        };
    }

    public static string AqiCategory(double aqi)
    {
        if (aqi <= 50) return "Good";
        if (aqi <= 100) return "Moderate";
        if (aqi <= 150) return "Unhealthy for sensitive groups";
        if (aqi <= 200) return "Unhealthy";
        if (aqi <= 300) return "Very unhealthy";
        return "Hazardous";
    }

    public static double ToF(double c) => c * 9.0 / 5.0 + 32;
    public static double Temp(double c, bool fahrenheit) => fahrenheit ? ToF(c) : c;
    public static string TempText(double c, bool fahrenheit, int digits = 0)
        => (fahrenheit ? ToF(c) : c).ToString(digits == 0 ? "0" : "0.#", CultureInfo.InvariantCulture) + (fahrenheit ? "°F" : "°C");
    public static string WindText(double kmh, bool fahrenheit)
    {
        if (fahrenheit)
        {
            var mph = kmh * 0.621371;
            return mph.ToString("0.#", CultureInfo.InvariantCulture) + " mph";
        }
        return kmh.ToString("0.#", CultureInfo.InvariantCulture) + " km/h";
    }
    public static string PrecipText(double mm, bool fahrenheit)
        => fahrenheit ? (mm / 25.4).ToString("0.##", CultureInfo.InvariantCulture) + " in" : mm.ToString("0.#", CultureInfo.InvariantCulture) + " mm";

    public static string WindArrow(int degrees) => degrees switch
    {
        >= 337 or < 23 => "↑",
        < 68 => "↗",
        < 113 => "→",
        < 158 => "↘",
        < 203 => "↓",
        < 248 => "↙",
        < 293 => "←",
        _ => "↖",
    };

    /// <summary>The one-line Solar readout under the 24-hour strip.</summary>
    public static string Readout(WeatherSnapshot s, bool fahrenheit)
    {
        // 4.5.1 — tolerant of legacy / partial snapshots (null Current or Days) so an old saved
        // weather card can never crash the window.
        if (s is null) return "";
        var cur = s.Current ?? new WeatherCurrent();
        var days = s.Days ?? new List<DailyPoint>();
        var (label, _) = DescribeCode(cur.WeatherCode, cur.IsDay);
        var l = label.ToLowerInvariant();
        var article = (l.StartsWith('a') || l.StartsWith('e') || l.StartsWith('i') || l.StartsWith('o') || l.StartsWith('u')) ? "an" : "a";
        var temp = TempText(cur.TempC, fahrenheit);
        var hi = days.Count > 0 ? TempText(days[0].MaxC, fahrenheit) : temp;
        var lo = days.Count > 0 ? TempText(days[0].MinC, fahrenheit) : temp;
        var feel = cur.TempC <= 8 ? "cold " : cur.TempC >= 26 ? "warm " : "";
        return $"It’s {l} and {feel}in {s.PlaceName} right now, around {temp} — highs near {hi} and lows near {lo} today.";
    }

    public static string ShortClock(string iso)
    {
        var t = ParseTime(iso);
        return t.ToString("h:mm tt", CultureInfo.InvariantCulture);
    }

    public static DateTime ParseTime(string iso)
    {
        if (DateTime.TryParse(iso, CultureInfo.InvariantCulture, DateTimeStyles.None, out var dt)) return dt;
        return DateTime.Now;
    }

    private static string Str(JsonElement e, string name)
        => e.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.String ? v.GetString() ?? "" : "";

    private static double Num(JsonElement e, string name)
        => e.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.Number ? v.GetDouble() : 0;

    private static List<string> StrArray(JsonElement e, string name)
    {
        var list = new List<string>();
        if (!e.TryGetProperty(name, out var arr) || arr.ValueKind != JsonValueKind.Array) return list;
        foreach (var x in arr.EnumerateArray()) list.Add(x.ValueKind == JsonValueKind.String ? x.GetString() ?? "" : "");
        return list;
    }

    private static List<double> NumArray(JsonElement e, string name)
    {
        var list = new List<double>();
        if (!e.TryGetProperty(name, out var arr) || arr.ValueKind != JsonValueKind.Array) return list;
        foreach (var x in arr.EnumerateArray()) list.Add(x.ValueKind == JsonValueKind.Number ? x.GetDouble() : 0);
        return list;
    }

    private static double At(List<double> list, int i) => i >= 0 && i < list.Count ? list[i] : 0;

    /// <summary>4.5.0 — releases the service's HttpClient when the window closes.</summary>
    public void Dispose()
    {
        try { _http.Dispose(); } catch (Exception) { }
    }
}

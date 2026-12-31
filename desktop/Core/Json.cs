using System;
using System.Collections;
using System.Collections.Generic;
using System.Linq;
using System.Web.Script.Serialization;

namespace MlController.Core;

/// <summary>JSON tanpa pustaka tambahan. Isi yang tidak ada atau salah jenis menjadi nilai bawaan, bukan galat.</summary>
sealed class Json
{
    readonly Dictionary<string, object> _values;

    Json(Dictionary<string, object> values) => _values = values;

    public static Json Parse(string text)
    {
        try
        {
            return new JavaScriptSerializer().DeserializeObject(text) is Dictionary<string, object> values
                ? new Json(values)
                : null;
        }
        catch (ArgumentException)
        {
            return null;
        }
        catch (InvalidOperationException)
        {
            return null;
        }
    }

    public static string Write(IDictionary<string, object> values) => new JavaScriptSerializer().Serialize(values);

    public IEnumerable<string> Keys => _values.Keys;

    public bool Has(string key) => _values.TryGetValue(key, out var value) && value != null;

    public string Text(string key, string fallback = null) =>
        _values.TryGetValue(key, out var value) && value is string text ? text : fallback;

    public bool Flag(string key, bool fallback = false) =>
        _values.TryGetValue(key, out var value) && value is bool flag ? flag : fallback;

    public int Number(string key, int fallback = 0) =>
        _values.TryGetValue(key, out var value) && value is int number ? number : fallback;

    public Json Child(string key) =>
        _values.TryGetValue(key, out var value) && value is Dictionary<string, object> child ? new Json(child) : null;

    public IEnumerable<Json> Children(string key) =>
        Items(key).OfType<Dictionary<string, object>>().Select(child => new Json(child));

    public IEnumerable<string> Texts(string key) => Items(key).OfType<string>();

    IEnumerable<object> Items(string key) =>
        _values.TryGetValue(key, out var value) && value is IEnumerable list && value is not string
            ? list.Cast<object>()
            : Enumerable.Empty<object>();
}

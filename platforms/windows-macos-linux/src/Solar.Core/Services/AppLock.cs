using System.Security.Cryptography;
using System.Text;

namespace Solar.Core.Services;

/// <summary>App Lock PIN — salted SHA-256 (PBKDF2-HMAC-SHA256), never stored in plain text.</summary>
public static class AppLock
{
    public const int Iterations = 12000;

    public static bool IsValidPin(string? pin) => !string.IsNullOrEmpty(pin) && System.Text.RegularExpressions.Regex.IsMatch(pin, @"^\d{4,8}$");

    public static (string Hash, string Salt) CreatePin(string pin)
    {
        if (!IsValidPin(pin)) throw new ArgumentException("A PIN is 4 to 8 digits.", nameof(pin));
        var saltBytes = RandomNumberGenerator.GetBytes(16);
        var hash = Hash(pin, saltBytes);
        return (Convert.ToBase64String(hash), Convert.ToBase64String(saltBytes));
    }

    public static bool VerifyPin(string? pin, string? hashBase64, string? saltBase64)
    {
        if (string.IsNullOrEmpty(pin) || string.IsNullOrEmpty(hashBase64) || string.IsNullOrEmpty(saltBase64)) return false;
        try
        {
            var salt = Convert.FromBase64String(saltBase64);
            var expected = Convert.FromBase64String(hashBase64);
            var actual = Hash(pin, salt);
            return CryptographicOperations.FixedTimeEquals(expected, actual);
        }
        catch (FormatException)
        {
            return false;
        }
    }

    private static byte[] Hash(string pin, byte[] salt)
    {
        var pinBytes = Encoding.UTF8.GetBytes(pin);
        return Rfc2898DeriveBytes.Pbkdf2(pinBytes, salt, Iterations, HashAlgorithmName.SHA256, 32);
    }
}

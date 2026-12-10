using System.ComponentModel;
using System.IO;
using System.Runtime.InteropServices;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;

namespace BhavishyaCallingPlugin;

public sealed class DeviceState
{
    public string DeviceId { get; set; } = "";
    public string DeviceSecret { get; set; } = "";
    public string? AccountName { get; set; }
    public bool NotificationsEnabled { get; set; } = true;
}

internal static class DeviceStateStore
{
    private static readonly string DirectoryPath = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
        "Bhavishya",
        "CallingPlugin");
    private static readonly string StatePath = Path.Combine(DirectoryPath, "device.dat");

    public static DeviceState LoadOrCreate()
    {
        Directory.CreateDirectory(DirectoryPath);
        if (!File.Exists(StatePath)) return CreateAndSave();

        var json = Encoding.UTF8.GetString(Transform(File.ReadAllBytes(StatePath), protect: false));
        var state = JsonSerializer.Deserialize<DeviceState>(json);
        if (state is null
            || !System.Text.RegularExpressions.Regex.IsMatch(state.DeviceId, "^[A-Za-z0-9_-]{12,80}$")
            || !System.Text.RegularExpressions.Regex.IsMatch(state.DeviceSecret, "^[A-Za-z0-9_-]{43}$"))
        {
            throw new InvalidDataException("The saved PC pairing data is invalid.");
        }
        return state;
    }

    public static DeviceState Reset()
    {
        if (File.Exists(StatePath)) File.Delete(StatePath);
        return CreateAndSave();
    }

    public static void Save(DeviceState state)
    {
        Directory.CreateDirectory(DirectoryPath);
        var json = JsonSerializer.SerializeToUtf8Bytes(state);
        var protectedBytes = Transform(json, protect: true);
        var temporaryPath = StatePath + ".tmp";
        File.WriteAllBytes(temporaryPath, protectedBytes);
        File.Move(temporaryPath, StatePath, overwrite: true);
    }

    private static DeviceState CreateAndSave()
    {
        var state = new DeviceState
        {
            DeviceId = Guid.NewGuid().ToString("N"),
            DeviceSecret = Convert.ToBase64String(RandomNumberGenerator.GetBytes(32))
                .TrimEnd('=')
                .Replace('+', '-')
                .Replace('/', '_')
        };
        Save(state);
        return state;
    }

    private static byte[] Transform(byte[] data, bool protect)
    {
        var input = new DataBlob { Length = data.Length, Data = Marshal.AllocHGlobal(data.Length) };
        Marshal.Copy(data, 0, input.Data, data.Length);
        try
        {
            DataBlob output;
            var succeeded = protect
                ? CryptProtectData(ref input, null, IntPtr.Zero, IntPtr.Zero, IntPtr.Zero, 0, out output)
                : CryptUnprotectData(ref input, IntPtr.Zero, IntPtr.Zero, IntPtr.Zero, IntPtr.Zero, 0, out output);
            if (!succeeded) throw new Win32Exception(Marshal.GetLastWin32Error(), "Could not protect this PC's pairing data.");

            try
            {
                var result = new byte[output.Length];
                Marshal.Copy(output.Data, result, 0, output.Length);
                return result;
            }
            finally
            {
                LocalFree(output.Data);
            }
        }
        finally
        {
            Marshal.FreeHGlobal(input.Data);
        }
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct DataBlob
    {
        public int Length;
        public IntPtr Data;
    }

    [DllImport("crypt32.dll", SetLastError = true, CharSet = CharSet.Unicode)]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool CryptProtectData(
        ref DataBlob input,
        string? description,
        IntPtr optionalEntropy,
        IntPtr reserved,
        IntPtr prompt,
        uint flags,
        out DataBlob output);

    [DllImport("crypt32.dll", SetLastError = true)]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool CryptUnprotectData(
        ref DataBlob input,
        IntPtr description,
        IntPtr optionalEntropy,
        IntPtr reserved,
        IntPtr prompt,
        uint flags,
        out DataBlob output);

    [DllImport("kernel32.dll")]
    private static extern IntPtr LocalFree(IntPtr memory);
}

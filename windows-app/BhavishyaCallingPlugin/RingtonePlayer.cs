using System.IO;
using System.Media;
using Microsoft.Win32;

namespace BhavishyaCallingPlugin;

internal sealed class RingtonePlayer : IDisposable
{
    private SoundPlayer? _player;

    public void Start()
    {
        Stop();
        var soundPath = FindWindowsCallSound();
        if (soundPath is null)
            soundPath = CreateFallbackRingtone();

        try
        {
            _player = new SoundPlayer(soundPath);
            _player.Load();
            _player.PlayLooping();
        }
        catch
        {
            _player?.Dispose();
            _player = null;
            try
            {
                soundPath = CreateFallbackRingtone();
                _player = new SoundPlayer(soundPath);
                _player.Load();
                _player.PlayLooping();
            }
            catch
            {
                Stop();
            }
        }
    }

    public void Stop()
    {
        if (_player is null) return;
        try { _player.Stop(); } catch { }
        _player.Dispose();
        _player = null;
    }

    private static string? FindWindowsCallSound()
    {
        // Prefer the Windows call-ringing event; fall back to the active
        // Windows notification sound if that event is not configured.
        string[] events =
        [
            @"AppEvents\Schemes\Apps\.Default\WindowsCallRinging\.Current",
            @"AppEvents\Schemes\Apps\.Default\SystemNotification\.Current",
            @"AppEvents\Schemes\Apps\.Default\SystemAsterisk\.Current"
        ];

        foreach (var eventKey in events)
        {
            try
            {
                using var key = Registry.CurrentUser.OpenSubKey(eventKey);
                var configured = key?.GetValue(null) as string;
                if (string.IsNullOrWhiteSpace(configured)) continue;
                var path = Environment.ExpandEnvironmentVariables(configured.Trim().Trim('"'));
                if (File.Exists(path)) return path;
            }
            catch
            {
                // Continue to the next Windows sound event.
            }
        }

        return null;
    }

    private static string CreateFallbackRingtone()
    {
        var directory = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
            "Bhavishya", "CallingPlugin");
        Directory.CreateDirectory(directory);
        var path = Path.Combine(directory, "incoming-call-fallback.wav");
        if (File.Exists(path)) return path;

        const int sampleRate = 22050;
        const short bitsPerSample = 16;
        const short channels = 1;
        const double firstTone = 440.0;
        const double secondTone = 554.37;
        const int ringOneMs = 420;
        const int pauseOneMs = 180;
        const int ringTwoMs = 420;
        const int pauseTwoMs = 780;
        var totalMs = ringOneMs + pauseOneMs + ringTwoMs + pauseTwoMs;
        var sampleCount = sampleRate * totalMs / 1000;

        using var stream = File.Create(path);
        using var writer = new BinaryWriter(stream);
        var dataBytes = sampleCount * channels * (bitsPerSample / 8);
        writer.Write(System.Text.Encoding.ASCII.GetBytes("RIFF"));
        writer.Write(36 + dataBytes);
        writer.Write(System.Text.Encoding.ASCII.GetBytes("WAVE"));
        writer.Write(System.Text.Encoding.ASCII.GetBytes("fmt "));
        writer.Write(16);
        writer.Write((short)1);
        writer.Write(channels);
        writer.Write(sampleRate);
        writer.Write(sampleRate * channels * bitsPerSample / 8);
        writer.Write((short)(channels * bitsPerSample / 8));
        writer.Write(bitsPerSample);
        writer.Write(System.Text.Encoding.ASCII.GetBytes("data"));
        writer.Write(dataBytes);

        for (var i = 0; i < sampleCount; i++)
        {
            var timeMs = i * 1000.0 / sampleRate;
            var firstRing = timeMs < ringOneMs;
            var secondRingStart = ringOneMs + pauseOneMs;
            var secondRing = timeMs >= secondRingStart && timeMs < secondRingStart + ringTwoMs;
            var sample = 0.0;
            if (firstRing || secondRing)
            {
                var phase = i / (double)sampleRate;
                var elapsedInRing = firstRing ? timeMs : timeMs - secondRingStart;
                var fadeIn = Math.Min(1.0, elapsedInRing / 18.0);
                var fadeOut = Math.Min(1.0, Math.Max(0.0, (ringOneMs - elapsedInRing) / 18.0));
                var envelope = Math.Min(fadeIn, fadeOut);
                sample = (Math.Sin(2 * Math.PI * firstTone * phase) * 0.34 +
                          Math.Sin(2 * Math.PI * secondTone * phase) * 0.22) * envelope;
            }
            var pcm = (short)Math.Clamp(sample * short.MaxValue, short.MinValue, short.MaxValue);
            writer.Write(pcm);
        }

        return path;
    }

    public void Dispose() => Stop();
}

using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.Net;
using System.Net.Http;
using System.Net.Http.Json;
using System.Text.Json;
using System.Text.RegularExpressions;
using System.Windows;
using Microsoft.Win32;
using Forms = System.Windows.Forms;

namespace BhavishyaCallingPlugin;

public partial class MainWindow : Window
{
    private const string PushServerUrl = "https://bhavishya-messenger-api.bhavishya-frontend.workers.dev";
    private const string CallingSiteUrl = "https://bhavishya369.github.io/Bhavishya/login.html";
    private const string StartupRegistryPath = @"Software\Microsoft\Windows\CurrentVersion\Run";
    private const string StartupValueName = "BhavishyaCallingPlugin";
    private static readonly HttpClient Http = new() { Timeout = TimeSpan.FromSeconds(20) };
    private readonly HashSet<string> _handledCallIds = [];
    private readonly Dictionary<string, IncomingCallWindow> _alerts = [];
    private readonly RingtonePlayer _ringtone = new();
    private DeviceState? _deviceState;
    private CancellationTokenSource? _pollCancellation;
    private Forms.NotifyIcon? _trayIcon;
    private Icon? _trayIconImage;
    private bool _exitRequested;

    public MainWindow()
    {
        InitializeComponent();
        InitializeTrayIcon();
        try
        {
            _deviceState = DeviceStateStore.LoadOrCreate();
        }
        catch (Exception error)
        {
            StatusText.Text = $"Could not load this PC's pairing data: {error.Message}";
            LinkButton.IsEnabled = false;
            ResetStateButton.Visibility = Visibility.Visible;
        }

        try
        {
            RegisterForStartup();
        }
        catch (Exception error)
        {
            StartupStatusText.Text = $"Could not enable Windows startup: {error.Message}";
        }
    }

    private void InitializeTrayIcon()
    {
        var iconPath = Path.Combine(AppContext.BaseDirectory, "Assets", "BhavishyaCallingPlugin.ico");
        _trayIconImage = new Icon(iconPath);
        var menu = new Forms.ContextMenuStrip();
        menu.Items.Add("Open Bhavishya Calling Plugin", null, (_, _) => ShowWindow());
        menu.Items.Add("Exit", null, (_, _) => ExitPlugin());
        _trayIcon = new Forms.NotifyIcon
        {
            Icon = _trayIconImage,
            Text = "Bhavishya Calling Plugin",
            ContextMenuStrip = menu,
            Visible = true
        };
        _trayIcon.DoubleClick += (_, _) => ShowWindow();
    }

    public void StartInBackground()
    {
        if (_deviceState?.AccountName is { Length: > 0 } accountName && _deviceState.NotificationsEnabled)
        {
            StatusText.Text = $"Linked to {accountName}. Listening for incoming calls.";
            StartPolling();
        }
        Hide();
    }

    private static void RegisterForStartup()
    {
        var processPath = Environment.ProcessPath;
        if (string.IsNullOrWhiteSpace(processPath))
            throw new InvalidOperationException("Could not determine the plugin executable path.");

        var command = $"\"{processPath}\" --background";
        if (Path.GetFileNameWithoutExtension(processPath).Equals("dotnet", StringComparison.OrdinalIgnoreCase))
        {
            var entryAssemblyName = System.Reflection.Assembly.GetEntryAssembly()?.GetName().Name;
            var entryAssemblyPath = entryAssemblyName is null
                ? null
                : Path.Combine(AppContext.BaseDirectory, $"{entryAssemblyName}.dll");
            if (entryAssemblyPath is null || !File.Exists(entryAssemblyPath))
                throw new InvalidOperationException("Could not locate the plugin assembly for Windows startup.");
            command = $"\"{processPath}\" \"{entryAssemblyPath}\" --background";
        }

        using var runKey = Registry.CurrentUser.CreateSubKey(StartupRegistryPath, writable: true)
            ?? throw new InvalidOperationException("Could not access the current user's startup settings.");
        runKey.SetValue(StartupValueName, command, RegistryValueKind.String);
    }

    private void Window_Loaded(object sender, RoutedEventArgs e)
    {
        if (_deviceState is null) return;
        NotificationsEnabledCheckBox.IsChecked = _deviceState.NotificationsEnabled;
        if (_deviceState.AccountName is not { Length: > 0 } accountName)
        {
            if (!_deviceState.NotificationsEnabled)
                StatusText.Text = "Call notifications are disabled. Enable them and link this PC to receive alerts.";
            return;
        }
        UnlinkButton.Visibility = Visibility.Visible;
        if (_deviceState.NotificationsEnabled)
        {
            StatusText.Text = $"Linked to {accountName}. Listening for incoming calls.";
            StartPolling();
        }
        else
        {
            StatusText.Text = $"Linked to {accountName}. Call notifications are disabled.";
        }
    }

    private async void LinkButton_Click(object sender, RoutedEventArgs e)
    {
        if (_deviceState is null) return;
        var code = Regex.Replace(PairingCode.Text, @"\s+", "");
        if (!Regex.IsMatch(code, "^[A-Za-z0-9_-]{40,50}$"))
        {
            StatusText.Text = "Paste the complete one-time code shown in Calling settings.";
            return;
        }

        LinkButton.IsEnabled = false;
        StatusText.Text = "Linking this PC…";
        try
        {
            using var response = await Http.PostAsJsonAsync(
                $"{PushServerUrl}/calling/native-link/claim",
                new
                {
                    code,
                    deviceId = _deviceState.DeviceId,
                    deviceSecret = _deviceState.DeviceSecret,
                    platform = "windows"
                });
            var responseBody = await response.Content.ReadAsStringAsync();
            if (!response.IsSuccessStatusCode) throw new InvalidOperationException(ReadApiError(responseBody));

            using var result = JsonDocument.Parse(responseBody);
            _deviceState.AccountName = result.RootElement.TryGetProperty("name", out var name)
                ? name.GetString()
                : "your Calling account";
            DeviceStateStore.Save(_deviceState);
            PairingCode.Clear();
            UnlinkButton.Visibility = Visibility.Visible;
            if (_deviceState.NotificationsEnabled)
            {
                StatusText.Text = $"Linked to {_deviceState.AccountName}. Listening for incoming calls.";
                StartPolling();
            }
            else
            {
                StatusText.Text = $"Linked to {_deviceState.AccountName}. Call notifications are disabled.";
            }
        }
        catch (Exception error)
        {
            StatusText.Text = $"Could not link this PC: {error.Message}";
        }
        finally
        {
            LinkButton.IsEnabled = true;
        }
    }

    private async void UnlinkButton_Click(object sender, RoutedEventArgs e)
    {
        if (_deviceState is null) return;
        UnlinkButton.IsEnabled = false;
        try
        {
            using var response = await Http.PostAsJsonAsync(
                $"{PushServerUrl}/calling/desktop/unlink",
                new { deviceId = _deviceState.DeviceId, deviceSecret = _deviceState.DeviceSecret });
            if (!response.IsSuccessStatusCode)
            {
                var responseBody = await response.Content.ReadAsStringAsync();
                if (response.StatusCode != HttpStatusCode.Unauthorized && response.StatusCode != HttpStatusCode.NotFound)
                    throw new InvalidOperationException(ReadApiError(responseBody));
            }
            _pollCancellation?.Cancel();
            _ringtone.Stop();
            _deviceState.AccountName = null;
            DeviceStateStore.Save(_deviceState);
            foreach (var alert in _alerts.Values.ToArray()) alert.Close();
            _alerts.Clear();
            UnlinkButton.Visibility = Visibility.Collapsed;
            StatusText.Text = "This PC has been unlinked.";
        }
        catch (Exception error)
        {
            StatusText.Text = $"Could not unlink this PC: {error.Message}";
        }
        finally
        {
            UnlinkButton.IsEnabled = true;
        }
    }

    private void OpenCallingButton_Click(object sender, RoutedEventArgs e)
    {
        try
        {
            Process.Start(new ProcessStartInfo(CallingSiteUrl) { UseShellExecute = true });
        }
        catch (Exception error)
        {
            StatusText.Text = $"Could not open the Calling website: {error.Message}";
        }
    }

    private void NotificationsEnabled_Click(object sender, RoutedEventArgs e)
    {
        if (_deviceState is null) return;

        var previousValue = _deviceState.NotificationsEnabled;
        var enabled = NotificationsEnabledCheckBox.IsChecked == true;
        _deviceState.NotificationsEnabled = enabled;
        try
        {
            DeviceStateStore.Save(_deviceState);
        }
        catch (Exception error)
        {
            _deviceState.NotificationsEnabled = previousValue;
            NotificationsEnabledCheckBox.IsChecked = previousValue;
            StatusText.Text = $"Could not save the notification setting: {error.Message}";
            return;
        }

        if (!enabled)
        {
            _pollCancellation?.Cancel();
            _ringtone.Stop();
            foreach (var alert in _alerts.Values.ToArray()) alert.Close();
            _alerts.Clear();
            StatusText.Text = _deviceState.AccountName is { Length: > 0 } accountName
                ? $"Linked to {accountName}. Call notifications are disabled."
                : "Call notifications are disabled. Link this PC to receive alerts.";
            return;
        }

        if (_deviceState.AccountName is { Length: > 0 } linkedAccount)
        {
            StatusText.Text = $"Linked to {linkedAccount}. Listening for incoming calls.";
            StartPolling();
        }
        else
        {
            StatusText.Text = "Call notifications are enabled. Link this PC to receive alerts.";
        }
    }

    private void ResetStateButton_Click(object sender, RoutedEventArgs e)
    {
        try
        {
            _deviceState = DeviceStateStore.Reset();
            ResetStateButton.Visibility = Visibility.Collapsed;
            LinkButton.IsEnabled = true;
            StatusText.Text = "Local pairing data was reset. Paste a new code from Calling settings.";
        }
        catch (Exception error)
        {
            StatusText.Text = $"Could not reset local pairing data: {error.Message}";
        }
    }

    private void StartPolling()
    {
        _pollCancellation?.Cancel();
        _pollCancellation = new CancellationTokenSource();
        _ = PollIncomingCallsAsync(_pollCancellation.Token);
    }

    private async Task PollIncomingCallsAsync(CancellationToken cancellationToken)
    {
        while (!cancellationToken.IsCancellationRequested && _deviceState is not null)
        {
            try
            {
                using var response = await Http.PostAsJsonAsync(
                    $"{PushServerUrl}/calling/desktop/incoming",
                    new { deviceId = _deviceState.DeviceId, deviceSecret = _deviceState.DeviceSecret },
                    cancellationToken);
                var responseBody = await response.Content.ReadAsStringAsync(cancellationToken);
                if (response.StatusCode == HttpStatusCode.Unauthorized)
                {
                    await Dispatcher.InvokeAsync(() =>
                    {
                        _deviceState!.AccountName = null;
                        DeviceStateStore.Save(_deviceState);
                        UnlinkButton.Visibility = Visibility.Collapsed;
                        StatusText.Text = "This PC is no longer linked. Pair it again from Calling settings.";
                    });
                    return;
                }
                if (!response.IsSuccessStatusCode) throw new InvalidOperationException(ReadApiError(responseBody));
                var result = JsonSerializer.Deserialize<IncomingCallsResponse>(
                    responseBody,
                    new JsonSerializerOptions(JsonSerializerDefaults.Web));
                await Dispatcher.InvokeAsync(() => SyncIncomingCalls(result?.Calls ?? []));
            }
            catch (OperationCanceledException) when (cancellationToken.IsCancellationRequested)
            {
                return;
            }
            catch (Exception error)
            {
                await Dispatcher.InvokeAsync(() => StatusText.Text = $"Waiting to reconnect: {error.Message}");
            }

            try
            {
                await Task.Delay(TimeSpan.FromSeconds(2.5), cancellationToken);
            }
            catch (OperationCanceledException) when (cancellationToken.IsCancellationRequested)
            {
                return;
            }
        }
    }

    private void SyncIncomingCalls(IReadOnlyCollection<IncomingCall> calls)
    {
        if (_deviceState?.NotificationsEnabled != true) return;

        var activeCallIds = calls.Select(call => call.CallId).ToHashSet(StringComparer.Ordinal);
        foreach (var stale in _alerts.Keys.Where(callId => !activeCallIds.Contains(callId)).ToArray())
        {
            _alerts[stale].Close();
            _alerts.Remove(stale);
        }

        foreach (var call in calls)
        {
            if (string.IsNullOrWhiteSpace(call.CallId) || _handledCallIds.Contains(call.CallId) || _alerts.ContainsKey(call.CallId))
                continue;
            var alert = new IncomingCallWindow(call);
            alert.ActionRequested += HandleCallAction;
            alert.Dismissed += callId => _handledCallIds.Add(callId);
            alert.Closed += (_, _) =>
            {
                _alerts.Remove(call.CallId);
                if (_alerts.Count == 0) _ringtone.Stop();
            };
            _alerts.Add(call.CallId, alert);
            alert.Show();
            _ringtone.Start();
        }
    }

    private void HandleCallAction(IncomingCall call, string action)
    {
        _handledCallIds.Add(call.CallId);
        try
        {
            var actionParameter = action == "accept" ? "acceptCall" : "rejectCall";
            var handoff = new UriBuilder(CallingSiteUrl)
            {
                Query = $"incomingCall={Uri.EscapeDataString(call.CallId)}&{actionParameter}=1"
            };
            Process.Start(new ProcessStartInfo(handoff.Uri.AbsoluteUri) { UseShellExecute = true });
            StatusText.Text = $"{(action == "accept" ? "Accepting" : "Declining")} the call in your browser.";
        }
        catch (Exception error)
        {
            _handledCallIds.Remove(call.CallId);
            StatusText.Text = $"Could not open the call in your browser: {error.Message}";
        }
    }

    private static string ReadApiError(string responseBody)
    {
        try
        {
            using var json = JsonDocument.Parse(responseBody);
            if (json.RootElement.TryGetProperty("error", out var error) && !string.IsNullOrWhiteSpace(error.GetString()))
                return error.GetString()!;
        }
        catch (JsonException)
        {
        }
        return "The Calling server returned an unexpected response.";
    }

    private void ShowWindow()
    {
        Show();
        WindowState = WindowState.Normal;
        Activate();
    }

    private void ExitPlugin()
    {
        _exitRequested = true;
        _pollCancellation?.Cancel();
        _ringtone.Stop();
        _ringtone.Dispose();
        _trayIcon?.Dispose();
        _trayIconImage?.Dispose();
        Close();
        System.Windows.Application.Current.Shutdown();
    }

    private void Window_Closing(object? sender, System.ComponentModel.CancelEventArgs e)
    {
        if (_exitRequested) return;
        e.Cancel = true;
        Hide();
    }
}

using System.Windows;

namespace BhavishyaCallingPlugin;

public partial class IncomingCallWindow : Window
{
    private readonly IncomingCall _call;

    public event Action<IncomingCall, string>? ActionRequested;
    public event Action<string>? Dismissed;

    public IncomingCallWindow(IncomingCall call)
    {
        InitializeComponent();
        _call = call;
        CallTypeText.Text = $"Incoming {(call.Type == "video" ? "video" : "voice")} call";
        CallerNameText.Text = string.IsNullOrWhiteSpace(call.CallerName) ? "Bhavishya user" : call.CallerName;
        CallerInitialText.Text = CallerNameText.Text.Trim().FirstOrDefault().ToString().ToUpperInvariant();
    }

    private void AcceptButton_Click(object sender, RoutedEventArgs e)
    {
        ActionRequested?.Invoke(_call, "accept");
        Close();
    }

    private void DeclineButton_Click(object sender, RoutedEventArgs e)
    {
        ActionRequested?.Invoke(_call, "reject");
        Close();
    }

    protected override void OnClosed(EventArgs e)
    {
        base.OnClosed(e);
        Dismissed?.Invoke(_call.CallId);
    }
}

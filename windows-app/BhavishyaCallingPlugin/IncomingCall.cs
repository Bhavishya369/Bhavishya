namespace BhavishyaCallingPlugin;

public sealed class IncomingCall
{
    public string CallId { get; set; } = "";
    public string CallerName { get; set; } = "";
    public string CallerPhoto { get; set; } = "";
    public string Type { get; set; } = "audio";
    public long ExpiresAt { get; set; }
}

public sealed class IncomingCallsResponse
{
    public List<IncomingCall> Calls { get; set; } = [];
}

namespace BhavishyaCallingPlugin;

public partial class App : System.Windows.Application
{
    protected override void OnStartup(System.Windows.StartupEventArgs e)
    {
        base.OnStartup(e);
        var mainWindow = new MainWindow();
        MainWindow = mainWindow;

        if (Array.Exists(e.Args, argument =>
                string.Equals(argument, "--background", StringComparison.OrdinalIgnoreCase)))
        {
            mainWindow.StartInBackground();
        }
        else
        {
            mainWindow.Show();
        }
    }
}

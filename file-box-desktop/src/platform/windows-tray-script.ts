// Kept as source inside the compiled app; no downloaded helper or execution-policy changes.
// Use a cooked template: Bun escapes Unicode when bundling; String.raw would
// pass literal \uXXXX sequences to PowerShell instead of Chinese menu labels.
export const trayScript = `
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = New-Object System.Text.UTF8Encoding($false)
Add-Type -AssemblyName System.Windows.Forms
Add-Type -AssemblyName System.Drawing
Add-Type -TypeDefinition @'
using System;
using System.Threading;
public static class FileBoxParentPipe {
    public static volatile bool Closed;
    public static void Watch() {
        var thread = new Thread(() => { try { Console.In.ReadLine(); } finally { Closed = true; } });
        thread.IsBackground = true;
        thread.Start();
    }
}
'@
[System.Windows.Forms.Application]::EnableVisualStyles()
$tray = New-Object System.Windows.Forms.NotifyIcon
$menu = New-Object System.Windows.Forms.ContextMenuStrip
$timer = New-Object System.Windows.Forms.Timer
$keyPath = 'Software\\Microsoft\\Windows\\CurrentVersion\\Run'
$valueName = 'FileBox'
function Send-Event([string]$eventName) {
    [Console]::Out.WriteLine($eventName)
    [Console]::Out.Flush()
}
function Read-Startup {
    $key = [Microsoft.Win32.Registry]::CurrentUser.OpenSubKey($keyPath, $false)
    try {
        return ($null -ne $key -and $key.GetValue($valueName) -eq $env:FILEBOX_TRAY_STARTUP)
    } finally { if ($null -ne $key) { $key.Dispose() } }
}
try {
    $icon = New-Object System.Drawing.Icon($env:FILEBOX_TRAY_ICON)
    $tray.Icon = $icon
    $tray.Text = 'File Box'
    $open = $menu.Items.Add('打开 File Box')
    $open.add_Click({ Send-Event 'open' })
    $startup = New-Object System.Windows.Forms.ToolStripMenuItem('开机自启')
    $startup.Checked = Read-Startup
    [void]$menu.Items.Add($startup)
    $menu.add_Opening({ $startup.Checked = Read-Startup })
    $startup.add_Click({
        try {
            if ([string]::IsNullOrEmpty($env:FILEBOX_TRAY_STARTUP)) {
                throw '自启路径过长或无效，请将程序和数据目录移到较短的路径。'
            }
            $enabled = Read-Startup
            $key = [Microsoft.Win32.Registry]::CurrentUser.CreateSubKey($keyPath)
            try {
                if ($enabled) { $key.DeleteValue($valueName, $false) }
                else { $key.SetValue($valueName, $env:FILEBOX_TRAY_STARTUP, [Microsoft.Win32.RegistryValueKind]::String) }
            } finally { $key.Dispose() }
            $startup.Checked = Read-Startup
        } catch {
            $tray.ShowBalloonTip(5000, 'File Box', '无法修改开机自启，请检查路径长度和当前用户的注册表权限。', [System.Windows.Forms.ToolTipIcon]::Error)
        }
    })
    [void]$menu.Items.Add((New-Object System.Windows.Forms.ToolStripSeparator))
    $exitItem = $menu.Items.Add('退出 File Box')
    $exitItem.add_Click({ Send-Event 'exit'; [System.Windows.Forms.Application]::Exit() })
    $tray.ContextMenuStrip = $menu
    $tray.add_DoubleClick({ Send-Event 'open' })
    # A closed parent pipe also removes the tray when the service crashes.
    [FileBoxParentPipe]::Watch()
    $timer.Interval = 500
    $timer.add_Tick({
        if ([FileBoxParentPipe]::Closed) { [System.Windows.Forms.Application]::Exit() }
    })
    $timer.Start()
    $tray.Visible = $true
    Send-Event 'ready'
    [System.Windows.Forms.Application]::Run()
} catch {
    [Console]::Error.WriteLine('Windows tray initialization failed.')
    exit 1
} finally {
    $timer.Stop()
    $timer.Dispose()
    $tray.Visible = $false
    $tray.Dispose()
    $menu.Dispose()
    if ($null -ne $icon) { $icon.Dispose() }
}
`;

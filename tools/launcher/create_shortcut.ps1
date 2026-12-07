$repoRoot = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$desktop = [Environment]::GetFolderPath('Desktop')
$lnkPath = Join-Path $desktop '村民重装军武.lnk'
$shell = New-Object -ComObject WScript.Shell
$shortcut = $shell.CreateShortcut($lnkPath)
$shortcut.TargetPath = Join-Path $repoRoot 'Start-VillagerWarfare.bat'
$shortcut.WorkingDirectory = $repoRoot
$shortcut.IconLocation = (Join-Path $repoRoot 'tools\launcher\villager_warfare.ico') + ',0'
$shortcut.Description = '启动 村民重装军武 (Minecraft 1.21.1 NeoForge)'
$shortcut.WindowStyle = 1
$shortcut.Save()
Write-Output "Shortcut created: $lnkPath"

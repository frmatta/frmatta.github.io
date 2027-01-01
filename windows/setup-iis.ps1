<#
  Fr. Matta Library - IIS web site. Used by the installer only.
  -CheckPort 8090                     exit code 0 = free (or used by this site), 2 = in use
  -Install -Port 8090 [-Lan] [-LibraryData "D:\LibraryData"]
  -Remove
  Exit codes: 0 done, 1 error (see the log file), 2 port in use, 3 IIS module missing
#>
param([int]$CheckPort = 0, [switch]$Install, [switch]$Remove, [switch]$Stop, [int]$Port = 8090,
      [switch]$Lan, [string]$LibraryData = "", [string]$App = "", [string]$Log = "")
$ErrorActionPreference = "Stop"
$SiteName = "FrMattaLibrary"
$OldName = "FrMattaBooksLibrary"      # site made by version 3 (Setup-IIS.bat)
function Note($t) { if ($Log) { Add-Content -LiteralPath $Log -Value $t -Encoding UTF8 } }
function Has-IIS { [bool](Get-Service W3SVC -ErrorAction SilentlyContinue) }
function Our-Ports {
  if (-not (Has-IIS)) { return @() }
  Import-Module WebAdministration
  foreach ($s in Get-ChildItem IIS:\Sites) {
    foreach ($b in $s.Bindings.Collection) {
      if ($b.protocol -like "http*") {
        $p = $b.bindingInformation.Split(":")
        [pscustomobject]@{ Site = $s.Name; Port = [int]$p[$p.Length - 2] }
      }
    }
  }
}
function Remove-Site($name) {
  if (Test-Path "IIS:\Sites\$name") { Remove-Website -Name $name }
  if (Test-Path "IIS:\AppPools\$name") { Remove-WebAppPool -Name $name }
  Get-NetFirewallRule -DisplayName $name -ErrorAction SilentlyContinue | Remove-NetFirewallRule
}

try {
  if ($CheckPort) {
    $users = @(Our-Ports | Where-Object { $_.Port -eq $CheckPort })
    if ($users | Where-Object { $_.Site -ne $SiteName -and $_.Site -ne $OldName }) { exit 2 }
    if ($users) { exit 0 }
    $busy = [Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners() |
            Where-Object { $_.Port -eq $CheckPort }
    if ($busy) { exit 2 } else { exit 0 }
  }

  if ($Stop) {
    if (Has-IIS) {
      Import-Module WebAdministration
      if ((Test-Path "IIS:\AppPools\$SiteName") -and (Get-WebAppPoolState $SiteName).Value -ne "Stopped") { Stop-WebAppPool $SiteName }
      Start-Sleep -Seconds 2
    }
    exit 0
  }

  if ($Remove) {
    if (Has-IIS) { Import-Module WebAdministration; Remove-Site $SiteName }
    exit 0
  }

  if ($Install) {
    if (-not (Has-IIS)) {
      Note "Installing IIS"
      if ((Get-CimInstance Win32_OperatingSystem).ProductType -ne 1) {
        Install-WindowsFeature Web-Server, Web-Mgmt-Console | Out-Null
      } else {
        Enable-WindowsOptionalFeature -Online -NoRestart -All -FeatureName IIS-WebServerRole, IIS-WebServer, IIS-ManagementConsole | Out-Null
      }
    }
    Import-Module WebAdministration
    $mods = (Get-WebGlobalModule).Name
    if ($mods -contains "httpPlatformHandler") {
      $handler = '<add name="httpPlatformHandler" path="*" verb="*" modules="httpPlatformHandler" resourceType="Unspecified" />'
      $start = '<httpPlatform processPath=".\FrMattaLibrary.exe" arguments="--server" startupTimeLimit="60" startupRetryCount="3" stdoutLogEnabled="false" />'
    } elseif ($mods -contains "AspNetCoreModuleV2") {
      $handler = '<add name="aspNetCore" path="*" verb="*" modules="AspNetCoreModuleV2" resourceType="Unspecified" />'
      $start = '<aspNetCore processPath=".\FrMattaLibrary.exe" arguments="--server" hostingModel="OutOfProcess" startupTimeLimit="60" stdoutLogEnabled="false" />'
    } else { Note "HttpPlatformHandler is not installed"; exit 3 }
    $xml = "<?xml version=`"1.0`" encoding=`"utf-8`"?>`r`n<configuration>`r`n  <system.webServer>`r`n    <handlers>$handler</handlers>`r`n    $start`r`n  </system.webServer>`r`n</configuration>"
    Set-Content -LiteralPath (Join-Path $App "web.config") -Value $xml -Encoding UTF8

    Remove-Site $SiteName
    # the site of version 3 gives way only if it uses the same port
    if (@(Our-Ports | Where-Object { $_.Site -eq $OldName -and $_.Port -eq $Port })) { Remove-Site $OldName }
    New-WebAppPool -Name $SiteName | Out-Null
    Set-ItemProperty "IIS:\AppPools\$SiteName" managedRuntimeVersion ""
    Set-ItemProperty "IIS:\AppPools\$SiteName" processModel.idleTimeout ([TimeSpan]::Zero)
    $ip = if ($Lan) { "*" } else { "127.0.0.1" }
    New-Website -Name $SiteName -IPAddress $ip -Port $Port -PhysicalPath $App -ApplicationPool $SiteName | Out-Null

    $acct = "IIS AppPool\$SiteName"
    $data = Join-Path $App "UserData"
    New-Item -ItemType Directory -Force $data | Out-Null
    icacls $App /grant "${acct}:(OI)(CI)RX" /Q | Out-Null
    icacls $data /grant "${acct}:(OI)(CI)M" /Q | Out-Null
    if ($LibraryData) { icacls $LibraryData /grant "${acct}:(OI)(CI)RX" /Q | Out-Null }
    if ($Lan) {
      New-NetFirewallRule -DisplayName $SiteName -Direction Inbound -Protocol TCP -LocalPort $Port -Action Allow -Profile Domain,Private | Out-Null
    }
    Start-Website -Name $SiteName
    Note "Site ready on port $Port"
    exit 0
  }
} catch {
  Note ($_ | Out-String)
  exit 1
}

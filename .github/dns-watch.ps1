# Watches name resolution and the network configuration of a Windows runner while the tests run,
# to see whether (and for how long) switching the swarm mode breaks DNS lookups.
#
# Logs a line with a UTC timestamp whenever the DNS result or the configured DNS servers change,
# a snapshot of the network configuration at start and on every change,
# and a heartbeat every minute.
# The timestamps can be matched with the test log (e.g. "Registry not reachable after swarm init").
param(
  [Parameter(Mandatory = $true)][string]$LogFile,
  [string]$Name = "registry-1.docker.io",
  [int]$IntervalMs = 1000
)

function Now {
  (Get-Date).ToUniversalTime().ToString("yyyy-MM-ddTHH:mm:ss.fffZ")
}

function Write-Log([string]$Line) {
  Add-Content -Path $LogFile -Value $Line
}

function Write-Snapshot([string]$Reason) {
  Write-Log "----- $(Now) snapshot: $Reason"
  Write-Log (Get-NetAdapter | Format-Table -AutoSize Name, InterfaceDescription, Status | Out-String).TrimEnd()
  Write-Log (Get-NetIPAddress -AddressFamily IPv4 | Format-Table -AutoSize InterfaceAlias, IPAddress, PrefixOrigin | Out-String).TrimEnd()
  Write-Log (Get-DnsClientServerAddress -AddressFamily IPv4 | Where-Object { $_.ServerAddresses } | Format-Table -AutoSize InterfaceAlias, ServerAddresses | Out-String).TrimEnd()
  Write-Log ((docker network ls 2>&1) -join "`n")
  Write-Log "-----"
}

function Get-DnsServers {
  (Get-DnsClientServerAddress -AddressFamily IPv4 |
      Where-Object { $_.ServerAddresses } |
      ForEach-Object { "$($_.InterfaceAlias)=$($_.ServerAddresses -join ',')" }) -join "; "
}

Write-Log "$(Now) watching '$Name' every $IntervalMs ms"
Write-Snapshot "start"

$lastState = $null
$failedLookups = 0
$lastHeartbeat = Get-Date
while ($true) {
  try {
    # goes through the DNS client service, like the lookups of the Docker engine
    $result = Resolve-DnsName -Name $Name -Type A -QuickTimeout -ErrorAction Stop
    $dns = "ok ($(($result | Where-Object { $_.IPAddress } | Select-Object -First 1).IPAddress))"
    $dnsState = "ok"
  }
  catch {
    $failedLookups++
    $dns = "FAILED ($($_.Exception.Message))"
    $dnsState = "FAILED"
  }
  $servers = Get-DnsServers
  $state = "$dnsState | $servers"
  if ($state -ne $lastState) {
    Write-Log "$(Now) dns=$dns servers: $servers"
    if ($null -ne $lastState) {
      Write-Snapshot "change"
    }
    $lastState = $state
  }
  if (((Get-Date) - $lastHeartbeat).TotalSeconds -ge 60) {
    Write-Log "$(Now) heartbeat: dns=$dnsState, failed lookups so far: $failedLookups"
    $lastHeartbeat = Get-Date
  }
  Start-Sleep -Milliseconds $IntervalMs
}

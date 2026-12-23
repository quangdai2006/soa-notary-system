$ProjectRoot = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
Set-Location $ProjectRoot

$wslIp = ((wsl -e hostname -I) -split '\s+' | Where-Object { $_ -match '^\d+\.\d+\.\d+\.\d+$' } | Select-Object -First 1)
$winIp = (Get-NetIPAddress -AddressFamily IPv4 | Where-Object { $_.InterfaceAlias -like "vEthernet (WSL*" } | Select-Object -First 1 -ExpandProperty IPAddress)
if (-not $winIp) { $winIp = "172.30.192.1" }

Write-Host "==========================================================" -ForegroundColor Cyan
Write-Host "  KHOI DONG CUM WINDOWS ($winIp) -> BROKER ($wslIp`:1099)" -ForegroundColor Cyan
Write-Host "==========================================================" -ForegroundColor Cyan

Start-Process powershell -ArgumentList "-NoExit", "-Command", "java -jar '$ProjectRoot\service-storage\target\service-storage-1.0.0.jar' $wslIp 1099 $winIp 2002 storage-node-1"
Start-Sleep -Seconds 2

Start-Process powershell -ArgumentList "-NoExit", "-Command", "java -jar '$ProjectRoot\soa-gateway\target\soa-gateway-1.0.0.jar' $wslIp 1099 $winIp 8080"
Start-Sleep -Seconds 2

Start-Process javaw -ArgumentList "-jar", "$ProjectRoot\client-requester\target\client-requester-1.0.0.jar"
Start-Process javaw -ArgumentList "-jar", "$ProjectRoot\client-verifier\target\client-verifier-1.0.0.jar"
Start-Process javaw -ArgumentList "-jar", "$ProjectRoot\client-auditor\target\client-auditor-1.0.0.jar"
Start-Process javaw -ArgumentList "-jar", "$ProjectRoot\client-server-console\target\client-server-console-1.0.0.jar"
Write-Host "[OK] Da mo storage-node-1, soa-gateway va 4 ung dung client!" -ForegroundColor Green
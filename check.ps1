# ============================================================
#  LBS 附近券 · 端到端验收脚本（§10 全部用例）
#  用法：先保证应用已启动，然后
#        powershell -ExecutionPolicy Bypass -File check.ps1
#        指定端口：$env:LBS_BASE='http://localhost:8082'; powershell -File check.ps1
# ============================================================
$ErrorActionPreference = 'Continue'
$base = if ($env:LBS_BASE) { $env:LBS_BASE } else { 'http://localhost:8080' }
# 数据库账号密码走环境变量，别写死在脚本里
$DB_USER = if ($env:LBS_DB_USER) { $env:LBS_DB_USER } else { 'root' }
$DB_PASS = if ($env:LBS_DB_PASSWORD) { $env:LBS_DB_PASSWORD } else { 'CHANGE_ME' }
$GW_LAT = 23.1065; $GW_LNG = 113.3245      # 广州塔
$BJL_LAT = 23.1250; $BJL_LNG = 113.2640    # 北京路

$script:pass = 0
$script:fail = 0

function Ok($name, $cond, $detail) {
    if ($cond) { $script:pass++; Write-Host ("  [PASS] " + $name + "  " + $detail) -ForegroundColor Green }
    else { $script:fail++; Write-Host ("  [FAIL] " + $name + "  " + $detail) -ForegroundColor Red }
}

function Nearby($lat, $lng) {
    $r = curl.exe -s "$base/api/coupons/nearby?lat=$lat&lng=$lng" | ConvertFrom-Json
    return $r
}

# 把「商家聚合」结果拍平成券 id 集合
function CouponIds($resp) {
    return @($resp.data | ForEach-Object { $_.coupons } | ForEach-Object { $_.id })
}

function Claim($uid, $cid) {
    $r = curl.exe -s -X POST -H "X-User-Id: $uid" "$base/api/coupons/$cid/claim" | ConvertFrom-Json
    return $r.code
}

function JsonPut($url, $obj) {
    $tmp = Join-Path $env:TEMP ("chk_" + [guid]::NewGuid().ToString('N') + ".json")
    $json = if ($obj -is [string]) { $obj } else { $obj | ConvertTo-Json -Compress -Depth 6 }
    [IO.File]::WriteAllText($tmp, $json, (New-Object System.Text.UTF8Encoding($false)))
    $r = & curl.exe -s -X PUT -H "Content-Type: application/json; charset=utf-8" --data-binary "@$tmp" $url
    Remove-Item $tmp -ErrorAction SilentlyContinue
    return $r
}

# 券1 的完整请求体（用来上下架 / 恢复）
function Coupon1Payload($status) {
    return @{
        title = '满100减30'; type = 'CASH'; thresholdAmount = 100; discountAmount = 30;
        discountRate = $null; totalStock = 1000; remainingStock = 998;
        claimStartAt = '2026-01-01T00:00:00'; claimEndAt = '2027-12-31T23:59:59';
        validFrom = '2026-12-01'; validTo = '2027-12-31'; status = $status;
        description = '满100减30，咖啡甜品通用'
    }
}

Write-Host "`n=== LBS 附近券 · 端到端验收（$base）===`n" -ForegroundColor Cyan

# ---------- 1. 附近券：券1、券5 命中，距离正确 ----------
# 列表按商家聚合：一家店一张卡，卡内挂本店可用券
Write-Host "[1] 广州塔 (23.1065,113.3245) 附近券" -ForegroundColor Yellow
$r = Nearby $GW_LAT $GW_LNG
$cards = @($r.data)
$ids = CouponIds $r
Ok '券1、券5 可见' (($ids -contains 1) -and ($ids -contains 5)) ("实际券数: " + ($ids | Sort-Object -Unique).Count)
$c1 = $cards | Where-Object { $_.store.id -eq 1 }
Ok '券1 在广州塔店 0m' ($c1 -and ($c1.distanceMeters -eq 0) -and (@($c1.coupons.id) -contains 1)) ''
$c5 = $cards | Where-Object { $_.store.id -eq 6 }
$c5dist = if ($c5) { $c5.distanceMeters } else { -1 }
Ok '券5 在棠下店 4900m' ($c5 -and ($c5dist -eq 4900) -and (@($c5.coupons.id) -contains 5)) ("实际: " + $c5dist + "m")

$dists = @($cards | Select-Object -ExpandProperty distanceMeters)
$asc = $true
for ($i = 1; $i -lt $dists.Count; $i++) { if ([int]$dists[$i] -lt [int]$dists[$i-1]) { $asc = $false } }
Ok '列表按距离升序' $asc ("首 " + $dists[0] + "m / 尾 " + $dists[-1] + "m")

# ---------- 2. 不该出现的券 ----------
Write-Host "[2] 业务过滤（券2超5km / 券3深圳 / 券4无库存 / 券6下架 / 券7未到时间）" -ForegroundColor Yellow
foreach ($id in @(2, 3, 4, 6, 7)) {
    Ok ("券" + $id + " 不可见") (-not ($ids -contains $id)) ''
}

# ---------- 3. 领券 ----------
Write-Host "[3] 领券：首次成功 / 重复 4001 / 抢光 4002 / 下架 4003 / 未到时间 4004 / 不存在 404" -ForegroundColor Yellow
$u = 'chk_' + [guid]::NewGuid().ToString('N').Substring(0, 8)
Ok '首次领券1 -> 0' ((Claim $u 1) -eq 0) ''
Ok '重复领券1 -> 4001' ((Claim $u 1) -eq 4001) ''
Ok '券4(库存0) -> 4002' ((Claim ($u + 'b') 4) -eq 4002) ''
Ok '券6(下架) -> 4003' ((Claim ($u + 'c') 6) -eq 4003) ''
Ok '券7(未到时间) -> 4004' ((Claim ($u + 'd') 7) -eq 4004) ''
Ok '券999(不存在) -> 404' ((Claim ($u + 'e') 999) -eq 404) ''
Ok '券5 可正常领取 -> 0' ((Claim ($u + 'f') 5) -eq 0) ''

# ---------- 4. 切定位点：北京路 ----------
Write-Host "[4] 切到北京路预设点 -> 券2 出现、券1 消失" -ForegroundColor Yellow
$r2 = Nearby $BJL_LAT $BJL_LNG
$cards2 = @($r2.data)
$ids2 = CouponIds $r2
Ok '北京路出现券2' ($ids2 -contains 2) ("实际券数: " + (@($ids2 | Sort-Object -Unique)).Count)
Ok '券2 在北京路店 0m' (($cards2 | Where-Object { $_.store.id -eq 5 }).distanceMeters -eq 0) ''
Ok '北京路看不到券1' (-not ($ids2 -contains 1)) ''

# ---------- 5. 管理端：下架 / 解绑 / 绑定 / 补库存 ----------
Write-Host "[5] 管理端改动 -> C 端跟着变" -ForegroundColor Yellow

# 5.1 下架券1
JsonPut "$base/api/admin/coupons/1" (Coupon1Payload 'OFFLINE') | Out-Null
$ids3 = CouponIds (Nearby $GW_LAT $GW_LNG)
Ok '下架券1 -> C 端消失' (-not ($ids3 -contains 1)) ''
JsonPut "$base/api/admin/coupons/1" (Coupon1Payload 'ONLINE') | Out-Null

# 5.2 解绑券1 全部门店
JsonPut "$base/api/admin/coupons/1/stores" '[]' | Out-Null
$ids4 = CouponIds (Nearby $GW_LAT $GW_LNG)
Ok '解绑券1 门店 -> C 端消失' (-not ($ids4 -contains 1)) ''
JsonPut "$base/api/admin/coupons/1/stores" '[1,2,3,4]' | Out-Null

# 5.3 券2 绑上广州塔店
JsonPut "$base/api/admin/coupons/2/stores" '[1]' | Out-Null
$ids5 = CouponIds (Nearby $GW_LAT $GW_LNG)
Ok '券2 绑广州塔店 -> C 端出现' ($ids5 -contains 2) ''
JsonPut "$base/api/admin/coupons/2/stores" '[5]' | Out-Null

# 5.4 券1 恢复上架后是否回来
$ids6 = CouponIds (Nearby $GW_LAT $GW_LNG)
Ok '券1 恢复上架 -> C 端回来' ($ids6 -contains 1) ''

# ---------- 6. 并发抢购 ----------
Write-Host "[6] 50 并发抢库存 10 的券" -ForegroundColor Yellow
docker exec lbs-mysql mysql "--user=$DB_USER" "--password=$DB_PASS" lbs_demo -e "update coupon set total_stock=10, remaining_stock=10 where id=5; delete from user_coupon where coupon_id=5;" 2>$null | Out-Null
$a = New-Object System.Collections.ArrayList
[void]$a.AddRange([string[]]@('--silent', '--parallel', '--parallel-max', '50', '--parallel-max-host', '50'))
for ($i = 1; $i -le 50; $i++) {
    if ($i -gt 1) { [void]$a.Add('--next') }
    [void]$a.AddRange([string[]]@('-X', 'POST', '-H', "X-User-Id: cc_$i", "$base/api/coupons/5/claim", '-w', "`n"))
}
$out = & curl.exe @a
$codes = @($out | Where-Object { $_ -and $_.Trim() } | ForEach-Object { try { ($_ | ConvertFrom-Json).code } catch { -1 } })
$success = @($codes | Where-Object { $_ -eq 0 }).Count
Ok '恰好 10 个成功' ($success -eq 10) ("实际: " + $success + " 成功 / " + ($codes.Count - $success) + " 失败")
$stock = (docker exec lbs-mysql mysql "--user=$DB_USER" "--password=$DB_PASS" lbs_demo -N -e "select remaining_stock from coupon where id=5;" 2>$null)
Ok '库存归零' (("$stock".Trim()) -eq '0') ("实际: " + "$stock".Trim())

# ---------- 恢复现场 ----------
Write-Host "[7] 恢复种子数据" -ForegroundColor Yellow
docker exec lbs-mysql mysql "--user=$DB_USER" "--password=$DB_PASS" lbs_demo -e "update coupon set total_stock=300, remaining_stock=300 where id=5; delete from user_coupon;" 2>$null | Out-Null
$final = CouponIds (Nearby $GW_LAT $GW_LNG)
Ok '恢复后券1、券5 仍在' ((($final -contains 1) -and ($final -contains 5))) ''

Write-Host ""
Write-Host ("=== 结果：PASS " + $script:pass + " / FAIL " + $script:fail + " ===") -ForegroundColor Cyan
if ($script:fail -gt 0) { exit 1 }

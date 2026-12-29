# Chạy các bài test và so mã thoát với kết quả mong đợi.
# Ví dụ: .\scripts\run-tests.ps1 -Only REG-02,REG-05 -Times 3
param(
    [int]$Seconds = 30,
    [int]$Times = 1,
    [string[]]$Only = @()      # mã bài, hoặc cả nhóm: REG, CHK, SET, TXN, LCK, WAT, OPS
)
[Console]::OutputEncoding = [Text.Encoding]::UTF8   # đọc đúng chữ có dấu từ Docker
Set-Location (Split-Path $PSScriptRoot -Parent)

# Mã thoát của Jepsen: 0 = dữ liệu đúng, 1 = tìm thấy sai, 2 = chưa đủ để kết luận, 255 = test bị hỏng.
# Reason là dòng phải có trong kết quả, để chắc rằng bài test báo sai vì đúng lý do:
# lệnh không chạy được cũng trả về mã 1.
$cases = @(
    @{ Id = 'REG-01'; Name = 'Đọc chuẩn, không gây lỗi';     Expect = 0; Options = @('--faults', 'none') }
    @{ Id = 'REG-02'; Name = 'Đọc chuẩn, cắt mạng';          Expect = 0; Options = @('--faults', 'partition') }
    @{ Id = 'REG-03'; Name = 'Đọc chuẩn, giết và treo node'; Expect = 0; Options = @('--faults', 'kill,pause') }
    @{ Id = 'REG-04'; Name = 'Đọc chuẩn, trộn mọi loại lỗi'; Expect = 0; Options = @('--faults', 'partition,kill,pause') }
    @{ Id = 'REG-05'; Name = 'Đọc tại chỗ, cắt mạng';        Expect = 1; Options = @('--faults', 'partition', '--serializable'); Reason = ':failures \[\d' }
    @{ Id = 'REG-06'; Name = 'Cắt trưởng nhóm';              Expect = 0; Options = @('--faults', 'leader') }

    # Nhóm CHK: cố ý cài lỗi vào bài test
    @{ Id = 'CHK-00'; Name = 'Đối chứng: treo quá nửa, code đúng'; Expect = 0; Options = @('--faults', 'stall', '--time-limit', '60', '--ops-per-key', '40') }
    @{ Id = 'CHK-01'; Name = 'Hết giờ mà ghi là :ok';              Expect = 1; Options = @('--faults', 'partition', '--bug', 'timeout-ok'); Reason = ':failures \[\d' }
    @{ Id = 'CHK-02'; Name = 'Hết giờ mà ghi là :fail';            Expect = 1; Options = @('--faults', 'stall', '--time-limit', '60', '--ops-per-key', '40', '--bug', 'timeout-fail'); Reason = ':failures \[\d' }
    @{ Id = 'CHK-03'; Name = 'Gây lỗi giả';                        Expect = 1; Options = @('--faults', 'partition', '--bug', 'fake-faults'); Reason = ':said-cut' }
    @{ Id = 'CHK-04'; Name = 'Quá ít thao tác';                    Expect = 2; Options = @('--faults', 'partition', '--time-limit', '3');   Reason = ':valid\? :unknown' }

    # Nhóm SET: phần tử đã báo xong thì không được mất
    @{ Id = 'SET-01'; Name = 'Thêm phần tử, cắt mạng';        Expect = 0; Options = @('-w', 'set', '--faults', 'partition') }
    @{ Id = 'SET-02'; Name = 'Thêm phần tử, giết từng nhóm';  Expect = 0; Options = @('-w', 'set', '--faults', 'kill') }
    @{ Id = 'SET-03'; Name = 'Thêm phần tử, giết cả 5 node';  Expect = 0; Options = @('-w', 'set', '--faults', 'kill-all', '--time-limit', '120') }
    @{ Id = 'SET-05'; Name = 'Cố ý quên ghi vài phần tử';     Expect = 1; Options = @('-w', 'set', '--faults', 'none', '--bug', 'drop-adds'); Reason = ':lost-count [1-9]' }

    # Nhóm TXN: giao dịch trên nhiều khóa
    @{ Id = 'TXN-01'; Name = 'Append, không gây lỗi';         Expect = 0; Options = @('-w', 'append', '--faults', 'none') }
    @{ Id = 'TXN-02'; Name = 'Append, cắt mạng';              Expect = 0; Options = @('-w', 'append', '--faults', 'partition') }
    @{ Id = 'TXN-03'; Name = 'Append, trộn mọi loại lỗi';     Expect = 0; Options = @('-w', 'append', '--faults', 'partition,kill,pause') }
    @{ Id = 'TXN-04'; Name = 'Chuyển tiền, cắt mạng';         Expect = 0; Options = @('-w', 'bank', '--faults', 'partition') }
    @{ Id = 'TXN-05'; Name = 'Chuyển tiền, bỏ so sánh';       Expect = 1; Options = @('-w', 'bank', '--faults', 'none', '--bug', 'no-compare'); Reason = ':wrong-total' }
    @{ Id = 'TXN-06'; Name = 'Append, bỏ so sánh';            Expect = 1; Options = @('-w', 'append', '--faults', 'none', '--bug', 'no-compare'); Reason = ':anomaly-types' }

    # Nhóm LCK: khóa có thời hạn
    @{ Id = 'LCK-01'; Name = 'Khóa, không gây lỗi';           Expect = 0; Options = @('-w', 'lock', '--faults', 'none') }
    @{ Id = 'LCK-02'; Name = 'Khách đứng hình quá hạn khóa';  Expect = 1; Options = @('-w', 'lock', '--faults', 'none', '--pause-clients', '--time-limit', '60'); Reason = ':lost-count [1-9]' }
    @{ Id = 'LCK-03'; Name = 'Như trên, có số thứ tự khóa';   Expect = 0; Options = @('-w', 'lock', '--faults', 'none', '--pause-clients', '--fencing', '--time-limit', '60'); Reason = ':rejected [1-9]' }

    # Nhóm WAT: theo dõi thay đổi
    @{ Id = 'WAT-01'; Name = 'Watch, không gây lỗi';          Expect = 0; Options = @('-w', 'watch', '--faults', 'none') }
    @{ Id = 'WAT-02'; Name = 'Watch, cắt mạng và giết node';  Expect = 0; Options = @('-w', 'watch', '--faults', 'partition,kill') }
    @{ Id = 'WAT-03'; Name = 'Watch, cố ý nối lại sai chỗ';   Expect = 1; Options = @('-w', 'watch', '--faults', 'none', '--bug', 'skip-event'); Reason = ':missing \[\[' }

    # Nhóm OPS: vận hành khi đang có tải
    @{ Id = 'OPS-01'; Name = 'Bớt và thêm node';              Expect = 0; Options = @('--faults', 'member', '--time-limit', '60') }
    @{ Id = 'OPS-02'; Name = 'Nén lịch sử';                   Expect = 0; Options = @('--faults', 'compact') }
)
$wanted = @(($Only -join ',') -split ',' | Where-Object { $_ })
$unknown = @($wanted | Where-Object { $w = $_; -not ($cases.Id | Where-Object { $_ -like "$w*" }) })
if ($unknown) { Write-Host "Không có bài: $($unknown -join ', ')"; exit 2 }

# Không tự bật cụm: nếu ai đó đã cố ý dừng nó thì phải để người dùng quyết định
$running = @(docker compose ps --status running --services 2>$null)
if ($running.Count -lt 6) { Write-Host 'Cụm chưa chạy đủ 6 container. Hãy chạy: docker compose up -d --wait'; exit 2 }

New-Item -ItemType Directory -Force logs | Out-Null
$bad = 0
foreach ($round in 1..$Times) {
    foreach ($c in $cases | Where-Object { $id = $_.Id; -not $wanted -or ($wanted | Where-Object { $id -like "$_*" }) }) {
        $log = "logs/$($c.Id)-$round.log"
        $options = $c.Options
        docker compose exec -T control lein run test --nodes n1,n2,n3,n4,n5 --concurrency 10 --time-limit $Seconds @options 2>$null |
            Out-File -Encoding utf8 $log
        $code = $LASTEXITCODE
        $ok = $code -eq $c.Expect -and (-not $c.Reason -or (Select-String -Path $log -Pattern $c.Reason -Quiet))
        if (-not $ok) { $bad++ }
        $verdict = if ($ok) { 'ĐÚNG MONG ĐỢI' } else { "KHÁC MONG ĐỢI (mong đợi $($c.Expect)), xem $log" }
        $color = if ($ok) { 'Green' } else { 'Red' }
        Write-Host ("Lần {0}  {1}  {2,-36} mã thoát {3}  {4}" -f $round, $c.Id, $c.Name, $code, $verdict) -ForegroundColor $color
    }
}
exit $bad

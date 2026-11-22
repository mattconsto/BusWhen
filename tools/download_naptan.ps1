param([string]$OutDir = "$PSScriptRoot\..\app\src\main\assets")

$ErrorActionPreference = 'Stop'
$url = 'https://naptan.api.dft.gov.uk/v1/access-nodes?atcoAreaCodes=010,017,018,019,160,360,460,920&dataFormat=xml'
$assetDir = [System.IO.Path]::GetFullPath($OutDir)
New-Item -ItemType Directory -Force -Path $assetDir | Out-Null
$gzPath = Join-Path $assetDir 'naptan.xml.gz'

Write-Host "Downloading NaPTAN feed..."
$tmp = Join-Path $env:TEMP ('naptan_' + [guid]::NewGuid().ToString('N') + '.xml')
try {
    $req = [System.Net.HttpWebRequest]::Create($url)
    $req.Timeout = 300000
    $req.ReadWriteTimeout = 300000
    $req.AutomaticDecompression = [System.Net.DecompressionMethods]::GZip -bor [System.Net.DecompressionMethods]::Deflate
    $resp = $req.GetResponse()
    $src = $resp.GetResponseStream()
    $file = [System.IO.File]::Create($tmp)
    try { $src.CopyTo($file) } finally { $file.Dispose(); $src.Dispose(); $resp.Dispose() }

    $rawLength = (Get-Item $tmp).Length
    Write-Host "Downloaded $rawLength bytes. Compressing..."

    $output = [System.IO.File]::Create($gzPath)
    try {
        $gz = [System.IO.Compression.GZipStream]::new($output, [System.IO.Compression.CompressionLevel]::Optimal, $false)
        try {
            $input = [System.IO.File]::OpenRead($tmp)
            try { $input.CopyTo($gz) } finally { $input.Dispose() }
        } finally { $gz.Dispose() }
    } finally { $output.Dispose() }

    $gzLength = (Get-Item $gzPath).Length
    Write-Host "Wrote $gzPath ($gzLength bytes, from $rawLength raw bytes)."
} finally {
    if (Test-Path $tmp) { Remove-Item $tmp -Force }
}

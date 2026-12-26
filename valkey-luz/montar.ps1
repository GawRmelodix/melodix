# Monta os APKs sem Gradle.  powershell -ExecutionPolicy Bypass -File valkey-luz\montar.ps1 [-App melodix-mobile]
# Precisa de: JDK 17, build-tools 35 e platform 35 em $Ferramentas (pastas jdk, build-tools, platforms).
param([ValidateSet('valkey-luz', 'melodix-mobile')][string]$App = 'valkey-luz', [string]$Ferramentas = (Join-Path $PSScriptRoot '..\..\..\ferramentas-android'), [string]$Python = (Join-Path $PSScriptRoot '..\.venv\Scripts\python.exe'))
$ErrorActionPreference = 'Stop'
$aqui = Join-Path (Split-Path $PSScriptRoot) $App; $F = (Resolve-Path $Ferramentas).Path
$jdk = (Get-ChildItem "$F\jdk" -Directory | Select-Object -First 1).FullName; $bt = "$F\build-tools\android-15"; $jar = "$F\platforms\android-35\android.jar"
$env:JAVA_HOME = $jdk; $env:Path = "$jdk\bin;$env:Path"
function Invoke-Etapa([string]$nome, [scriptblock]$b) { & $b; if ($LASTEXITCODE) { throw "falhou: $nome" } }

$o = Join-Path $aqui 'build'
if (Test-Path $o) { Remove-Item $o -Recurse -Force -Confirm:$false }
New-Item -ItemType Directory "$o\assets", "$o\classes", "$o\dex", "$o\res" | Out-Null
Invoke-Etapa 'pagina' { & $Python "$aqui\..\web\gerar.py" }
Copy-Item "$aqui\..\docs\index.html" "$o\assets"
if (Test-Path "$aqui\assets") { Copy-Item "$aqui\assets\*" "$o\assets" }      # valkey-luz: as músicas de teste
if ($App -eq 'melodix-mobile') { Invoke-Etapa 'leitor' { & $Python "$aqui\..\web\pecas.py" "$o\extra\assets\leitor" } }      # lê PDF e print sem internet
Invoke-Etapa 'imagens' { & $Python "$aqui\..\web\imagens.py" "$o\extra\assets\padrao" }      # papel de parede e olhos do visual padrão
Copy-Item "$aqui\res\*" "$o\res" -Recurse
Invoke-Etapa 'icone' { & $Python "$aqui\icone.py" "$o\res" }

$versao = [regex]::Match((Get-Content "$aqui\versao.txt" -Raw), '([\d.]+)\s+(\d+)')
Invoke-Etapa 'aapt2 compile' { & "$bt\aapt2.exe" compile --dir "$o\res" -o "$o\res.zip" }
Invoke-Etapa 'aapt2 link' { & "$bt\aapt2.exe" link "$o\res.zip" -I $jar --manifest "$aqui\AndroidManifest.xml" -A "$o\assets" --java "$o\gen" --version-name $versao.Groups[1].Value --version-code $versao.Groups[2].Value -o "$o\base.apk" }
$ort = if ($App -eq 'melodix-mobile') { (Resolve-Path "$F\onnxruntime-*\aar" | Select-Object -Last 1).Path }      # onnxruntime-android, do Maven Central, aberto como zip
$ortJar = if ($ort) { "$ort\classes.jar" }
$fontes = Get-ChildItem "$aqui\src", "$o\gen" -Recurse -Filter *.java | ForEach-Object FullName
Invoke-Etapa 'javac' { & javac -encoding UTF-8 -source 11 -target 11 -Xlint:-options -nowarn -classpath (($jar, $ortJar | Where-Object { $_ }) -join ';') -d "$o\classes" $fontes }
$classes = Get-ChildItem "$o\classes" -Recurse -Filter *.class | ForEach-Object FullName
Invoke-Etapa 'd8' { & java -cp "$bt\lib\d8.jar" com.android.tools.r8.D8 --release --min-api 26 --lib $jar --output "$o\dex" $classes $ortJar }
Invoke-Etapa 'dex no apk' { & jar uf "$o\base.apk" -C "$o\dex" classes.dex }
# o aapt2 do Windows grava subpastas com a barra invertida, e o Android não acha: quem põe as subpastas é o jar
if ($ort) {
    foreach ($a in 'arm64-v8a', 'armeabi-v7a') { New-Item -ItemType Directory "$o\nativo\lib\$a" | Out-Null; Copy-Item "$ort\jni\$a\*.so" "$o\nativo\lib\$a" }
    Invoke-Etapa 'motor no apk' { & jar uf "$o\base.apk" -C "$o\nativo" lib }
    # os modelos vão sem compressão: o app os usa direto do APK, sem copiar para a memória
    New-Item -ItemType Directory "$o\cru\assets\leitor" | Out-Null; Move-Item "$o\extra\assets\leitor\*.onnx" "$o\cru\assets\leitor"
    Invoke-Etapa 'modelos no apk' { & jar uf0 "$o\base.apk" -C "$o\cru" assets }
}
if (Test-Path "$o\extra") { Invoke-Etapa 'subpastas no apk' { & jar uf "$o\base.apk" -C "$o\extra" assets } }
Invoke-Etapa 'nomes' { & $Python -c "import sys,zipfile; sys.exit(any(chr(92) in i.orig_filename for i in zipfile.ZipFile(sys.argv[1]).infolist()))" "$o\base.apk" }
Invoke-Etapa 'zipalign' { & "$bt\zipalign.exe" -f -p 4 "$o\base.apk" "$o\alinhado.apk" }

# a chave identifica o app: sem ela não dá para lançar atualização por cima. Fica fora do Git.
$chave = Join-Path $aqui 'chave'
if (-not (Test-Path "$chave\$App.jks")) {
    New-Item -ItemType Directory -Force $chave | Out-Null
    $b = New-Object byte[] 24; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b)
    [IO.File]::WriteAllText("$chave\senha.txt", [BitConverter]::ToString($b).Replace('-', ''))
    $senha = [IO.File]::ReadAllText("$chave\senha.txt")
    $ErrorActionPreference = 'Continue'
    Invoke-Etapa 'keytool' { & keytool -genkeypair -keystore "$chave\$App.jks" -storepass $senha -keypass $senha -alias valkey -keyalg RSA -keysize 3072 -validity 12000 -dname "CN=$App" }
    $ErrorActionPreference = 'Stop'
}
$saida = Join-Path $aqui "..\dist\$App-$($versao.Groups[1].Value).apk"
Invoke-Etapa 'apksigner' { & java -jar "$bt\lib\apksigner.jar" sign --ks "$chave\$App.jks" --ks-pass "file:$chave\senha.txt" --out $saida "$o\alinhado.apk" }
Invoke-Etapa 'verificar' { & java -jar "$bt\lib\apksigner.jar" verify --min-sdk-version 26 $saida }
"pronto: $((Resolve-Path $saida).Path) $([math]::Round((Get-Item $saida).Length / 1KB)) KB"

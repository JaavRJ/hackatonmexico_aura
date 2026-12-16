# Voces del video con las voces de Windows (es-MX: Raul y Sabina). Sin cuentas ni descargas.
# Uso: powershell -NoProfile -ExecutionPolicy Bypass -File voces.ps1 [-Out render\voces]
param([string]$Out = "$PSScriptRoot\render\voces")

Add-Type -AssemblyName System.Runtime.WindowsRuntime
$null = [Windows.Media.SpeechSynthesis.SpeechSynthesizer, Windows.Media.SpeechSynthesis, ContentType = WindowsRuntime]
$null = [Windows.Storage.Streams.DataReader, Windows.Storage.Streams, ContentType = WindowsRuntime]
$asTask = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
    $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1' })[0]
function Await($op, [Type]$t) { $task = $asTask.MakeGenericMethod($t).Invoke($null, @($op)); $task.Wait() | Out-Null; $task.Result }

$voces = @{}
foreach ($v in [Windows.Media.SpeechSynthesis.SpeechSynthesizer]::AllVoices) {
    if ($v.Language -eq 'es-MX') { if ($v.DisplayName -match 'Raul') { $voces.raul = $v } elseif ($v.DisplayName -match 'Sabina') { $voces.sabina = $v } }
}
if (-not $voces.raul -or -not $voces.sabina) { throw "Faltan voces es-MX: $($voces.Keys -join ', ')" }

New-Item -ItemType Directory -Force -Path $Out | Out-Null
$synth = New-Object Windows.Media.SpeechSynthesis.SpeechSynthesizer

function Decir([string]$archivo, [string]$voz, [string]$texto, [string]$tono = '+0%', [string]$vel = '1.0') {
    $synth.Voice = $voces[$voz]
    $ssml = "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='es-MX'><prosody pitch='$tono' rate='$vel'>$texto</prosody></speak>"
    $st = Await ($synth.SynthesizeSsmlToStreamAsync($ssml)) ([Windows.Media.SpeechSynthesis.SpeechSynthesisStream])
    $rd = New-Object Windows.Storage.Streams.DataReader($st.GetInputStreamAt(0))
    $n = [uint32]$st.Size
    Await ($rd.LoadAsync($n)) ([uint32]) | Out-Null
    $b = New-Object byte[] $n
    $rd.ReadBytes($b)
    [IO.File]::WriteAllBytes((Join-Path $Out "$archivo.wav"), $b)
    Write-Output "$archivo.wav"
}

# --- Personajes (escenas animadas) ---
Decir '01_pepe'      raul   'Pura transferencia, jefe.'                                   '-20%' '0.95'
Decir '02_roberto'   raul   '¿Transfe... qué? <break time="300ms"/> Yo nomás quiero mis tortillas.' '+10%' '0.8'
Decir '03_sofi'      sabina '¿Y yo? <break time="200ms"/> ¡Ni cuenta tengo!'               '+25%' '1.1'
Decir '04_pitch'     sabina 'Cualquier wallet te deja pagar. AURA deja que alguien de confianza pague por ti, con sus reglas, sin que tú abras un banco.' '+0%' '1.0'
Decir '12_cierre'    raul   'Un toque... <break time="300ms"/> ¡y AURA hace el resto!'     '+10%' '0.85'

# --- Voz en off de la demo real (escenas 4 a 11 de video.md) ---
Decir '05_caja'      sabina 'Don Pepe cobra con AURA Negocios. El QR es un cobro CoDi real de pey.'
Decir '06_sofi_paga' sabina 'Sofi no tiene banco. Escanea, y AURA le pide el pago a su mamá.'
Decir '07_laura'     sabina 'Laura aprueba con un toque, desde su propio banco.'
Decir '08_pagado'    sabina 'pey avisa por webhook, y los dos ven: ¡Pagado!'
Decir '09_voz'       sabina 'Roberto ni escanea: lo pide con la voz. Un asistente compra por MCP en la tienda de Don Pepe.'
Decir '10_si'        sabina 'La inteligencia artificial nunca decide el dinero: solo crea el pedido. La que paga es Laura.'
Decir '11_reglas'    sabina 'Laura pone las reglas. Lo que se pasa, le pide permiso.'
Decir '11b_negocios' sabina 'Cualquier negocio cobra desde el navegador, sin terminal.'

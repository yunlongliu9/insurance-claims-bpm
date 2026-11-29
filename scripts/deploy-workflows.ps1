param(
    [string]$EngineRestUrl = 'http://localhost:8080/engine-rest'
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Push-Location $root
try {
    $files = @(
        'coverage-check.bpmn',
        'insurance_process_mod.bpmn',
        'eligibilityCheck.dmn',
        'manualReviewRules.dmn',
        'evaluateRequirements.dmn',
        'candidate-input.form'
    )

    $curlArgs = @('-fS', '-X', 'POST', "$($EngineRestUrl.TrimEnd('/'))/deployment/create", '-F', 'deployment-name=insurance-claims')
    foreach ($file in $files) {
        $type = if ($file.EndsWith('.form')) { 'application/json' } else { 'application/xml' }
        $curlArgs += @('-F', "$file=@src/main/resources/bpmn/$file;type=$type")
    }

    & curl.exe @curlArgs
    if ($LASTEXITCODE -ne 0) {
        throw "Workflow deployment failed (curl exit code $LASTEXITCODE)."
    }
}
finally {
    Pop-Location
}
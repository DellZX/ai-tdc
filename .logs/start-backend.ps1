. "E:\workSpace\trae-solo\refact\ai-tdc\env.ps1" | Out-Null
Set-Location "E:\workSpace\trae-solo\refact\ai-tdc\ai-tdc-backend"
mvn -DskipTests compile
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
mvn spring-boot:run "-Dspring-boot.run.profiles=local"

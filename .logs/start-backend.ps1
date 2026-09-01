. "E:\workSpace\trae-solo\refact\ai-tdc\env.ps1" | Out-Null
Set-Location "E:\workSpace\trae-solo\refact\ai-tdc\ai-tdc-backend"
mvn -q clean package -DskipTests "-Dmaven.compiler.encoding=UTF-8"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
java -jar "target\ai-tdc-backend-0.0.1-SNAPSHOT.jar" --spring.profiles.active=local

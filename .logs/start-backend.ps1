. "E:\workSpace\trae-solo\refact_back\ai-tdc\scripts\env.ps1" | Out-Null
Set-Location "E:\workSpace\trae-solo\refact_back\ai-tdc\ai-tdc-backend"
# 纯 Spring Boot 单体:配置全量在本地 application.yml,无 profile、无 Nacos
mvn -q clean package -DskipTests "-Dmaven.compiler.encoding=UTF-8"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
java -jar "target\ai-tdc-backend-0.0.1-SNAPSHOT.jar"

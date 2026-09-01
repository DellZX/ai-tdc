$ErrorActionPreference = "Stop"
# 加载项目环境变量（JDK 25 / Maven）
. "$PSScriptRoot\..\env.ps1" | Out-Null
Set-Location "$PSScriptRoot\..\ai-tdc-backend"
# 全量重建 JAR，避免 IDE 的 JDT 语言服务器污染 target/classes 导致运行时类缺失
mvn -q clean package -DskipTests "-Dmaven.compiler.encoding=UTF-8"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
# 用 JAR 运行（JAR 不会被 JDT 改写），指定 local profile
java -jar "target\ai-tdc-backend-0.0.1-SNAPSHOT.jar" --spring.profiles.active=local
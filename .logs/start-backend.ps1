. "E:\workSpace\trae-solo\refact\ai-tdc\env.ps1" | Out-Null
Set-Location "E:\workSpace\trae-solo\refact\ai-tdc\ai-tdc-backend"
# 本地启动直接使用测试环境配置:启动时从 Nacos 拉取 ai-tdc-test.yaml(已上传),不再使用 local profile
# 本地实例同样注册到 test 命名空间(127.0.0.1:8280, group=CENTER_SERVER_GROUP)
$env:NACOS_NAMESPACE = "test"
mvn -q clean package -DskipTests "-Dmaven.compiler.encoding=UTF-8"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
java -jar "target\ai-tdc-backend-0.0.1-SNAPSHOT.jar"

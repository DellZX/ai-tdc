@echo off
set PGHOME=e:\workSpace\trae-solo\refact\ai-tdc\.tools\pgsql
set PATH=%PGHOME%\bin;%PATH%
set PGDATA=%PGHOME%\data
if exist "%PGDATA%" rmdir /s /q "%PGDATA%"
mkdir "%PGDATA%"
"%PGHOME%\bin\initdb.exe" -D "%PGDATA%" -U postgres -E UTF8 --locale=C -A trust --debug 2>&1
echo INITDB_EXIT=%ERRORLEVEL%

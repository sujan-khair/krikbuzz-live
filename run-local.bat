@echo off
cd /d "%~dp0backend"
echo Starting Krikbuzz Live (Spring Boot + H2 + Live Demo Simulator) on http://localhost:8080 ...
mvn spring-boot:run

@echo off
set JAVA_HOME=D:\java\jdk\jdk21
set MAVEN_HOME=D:\apache\apache-maven-3.9.9-bin
set SERVER__PORT=8080
"D:\apache\apache-maven-3.9.9-bin\bin\mvn.cmd" -f "D:\毕业设计\reservoir-operation-management-system\pom.xml" -pl reservoir-app -am spring-boot:run -Dspring-boot.run.useTestClasspath=false > "D:\毕业设计\reservoir-operation-management-system\backend-run.log" 2>&1

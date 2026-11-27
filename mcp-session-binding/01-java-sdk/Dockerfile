# Lab image. Dependencies are resolved at build time (the only step that uses the network);
# reproduce.sh then runs the container with --network none.
FROM maven@sha256:e4a7ace3dc0d645ed97f8d9ad0b0d3f0b14fa8d150138f27f116d7105a639b82
# maven:3.9.11-eclipse-temurin-17
RUN set -e; apt-get update; apt-get install -y --no-install-recommends python3; rm -rf /var/lib/apt/lists/*
WORKDIR /lab
COPY pom.xml /lab/pom.xml
RUN mvn -q -B dependency:go-offline dependency:build-classpath -Dmdep.outputFile=/lab/cp.txt
COPY src /lab/src
RUN mvn -q -B -o compile
COPY attack.py /lab/attack.py

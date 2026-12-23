# The shop hub: a copy of the shop on a rented Linux server, which the main counter and laptops away from the shop
# sync with. It is the same jar as the counter app, started with --hub; it opens no window.
#
#   docker build -t medbilling-hub .
#   docker run -d --name medbilling-hub --restart unless-stopped -p 47800:47800 \
#     -v medbilling-hub:/var/lib/medbilling -e MEDBILLING_SHOP_KEY=ABCD-EFGH-JKLM-NPQR medbilling-hub
#
# The shop key is needed the first time, and again whenever the main counter makes a new one.

FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
COPY core core
COPY desktop desktop
RUN mvn -q -DskipTests package

FROM eclipse-temurin:21-jre
COPY --from=build /src/desktop/target/dist/medbilling.jar /opt/medbilling/medbilling.jar
VOLUME /var/lib/medbilling
EXPOSE 47800
# the first copy of the shop is held in memory while it arrives: let Java use most of the server's memory
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/opt/medbilling/medbilling.jar", \
    "--hub", "--port", "47800", "--data", "/var/lib/medbilling"]

"""Report OSV matches for the dependencies packaged in a Spring Boot JAR."""
from io import BytesIO
import json
import re
from zipfile import ZipFile
import sys
from urllib.request import Request, urlopen

groups = {
    "spring-boot": "org.springframework.boot",
    "spring-security": "org.springframework.security",
    "spring": "org.springframework",
    "tomcat-embed": "org.apache.tomcat.embed",
    "micrometer": "io.micrometer",
    "hibernate-core": "org.hibernate.orm",
    "hibernate-commons-annotations": "org.hibernate.common",
    "aspectjweaver": "org.aspectj",
    "postgresql": "org.postgresql",
}
packages = []
with ZipFile(sys.argv[1]) as application:
    for path in application.namelist():
        if not (path.startswith("BOOT-INF/lib/") and path.endswith(".jar")):
            continue
        artifact, version = re.fullmatch(r"(.+?)-(\d[^/]*)\.jar", path.rsplit("/", 1)[-1]).groups()
        with ZipFile(BytesIO(application.read(path))) as library:
            for properties in library.namelist():
                if properties.startswith("META-INF/maven/") and properties.endswith(f"/{artifact}/pom.properties"):
                    group = properties.split("/")[2]
                    break
            else:
                group = next(value for prefix, value in groups.items() if artifact == prefix or artifact.startswith(prefix + "-"))
        packages.append((group + ":" + artifact, version))

queries = [{"package": {"name": name, "ecosystem": "Maven"}, "version": version}
           for name, version in packages]
request = Request("https://api.osv.dev/v1/querybatch",
                  data=json.dumps({"queries": queries}).encode(),
                  headers={"Content-Type": "application/json"})
with urlopen(request, timeout=40) as response:
    results = json.load(response)["results"]
assert packages and len(results) == len(packages), "Incomplete OSV response"
findings = 0
for (name, version), result in zip(packages, results):
    for advisory in result.get("vulns", []):
        findings += 1
        print(name, version, advisory["id"])
print(f"Scanned {len(packages)} packaged Java dependencies, {findings} OSV matches.")
raise SystemExit(bool(findings))

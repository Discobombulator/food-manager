#!/bin/sh
set -eu

cd "$(dirname "$0")/../../.."
export DOCKER_HOST="unix://${XDG_RUNTIME_DIR:?Run this script from your Linux user session}/podman/podman.sock"
unset DOCKER_CONTEXT

docker-compose config --quiet
docker-compose ps --quiet >/dev/null

compose_config=$(docker-compose config --format json)
image_for() {
    printf '%s\n' "$compose_config" | node -e '
        const config = JSON.parse(require("node:fs").readFileSync(0, "utf8"));
        const image = config.services[process.argv[1]].image;
        if (!image) process.exit(1);
        console.log(image);
    ' "$1"
}

app_image=$(image_for app)
autentigo_image=$(image_for autentigo)
podman build --tag "$app_image" .
podman build --tag "$autentigo_image" ./autentigo
docker-compose up --detach --no-build --wait --wait-timeout 180

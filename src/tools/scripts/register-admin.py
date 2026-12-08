#!/usr/bin/env python3
"""Register a new Autentigo account and grant Food Manager catalog-admin access."""

import base64
import getpass
import http.cookiejar
import json
import os
import pathlib
import subprocess
import sys
import urllib.error
import urllib.request
import uuid


ROOT = pathlib.Path(__file__).resolve().parents[3]
NAMESPACE = "food_manager"
PERMISSION = f"{NAMESPACE}.manage_catalog"
ROLE = f"{NAMESPACE}.catalog_admin"


class ApiError(RuntimeError):
    def __init__(self, status, detail):
        super().__init__(detail)
        self.status = status
        self.detail = detail


def configured_port(name, default):
    value = os.environ.get(name)
    if value:
        return int(value)
    env_file = ROOT / ".env"
    if env_file.exists():
        for line in env_file.read_text().splitlines():
            if line.startswith(f"{name}="):
                return int(line.partition("=")[2].strip().strip("'\""))
    return default


def jwt_subject(token):
    try:
        payload = token.split(".")[1]
        payload += "=" * (-len(payload) % 4)
        return json.loads(base64.urlsafe_b64decode(payload)).get("sub")
    except (IndexError, ValueError, json.JSONDecodeError):
        return None


class FoodManagerClient:
    def __init__(self, base_url):
        self.base_url = base_url.rstrip("/")
        self.cookies = http.cookiejar.CookieJar()
        self.opener = urllib.request.build_opener(
            urllib.request.HTTPCookieProcessor(self.cookies)
        )

    def request(self, method, path, body=None, headers=None):
        data = None if body is None else json.dumps(body).encode()
        request_headers = {} if headers is None else dict(headers)
        if body is not None:
            request_headers["Content-Type"] = "application/json"
        request = urllib.request.Request(
            self.base_url + path,
            data=data,
            headers=request_headers,
            method=method,
        )
        try:
            with self.opener.open(request, timeout=20) as response:
                content = response.read()
                return None if not content else json.loads(content)
        except urllib.error.HTTPError as error:
            detail = error.read().decode(errors="replace")
            raise ApiError(
                error.code,
                f"Food Manager rejected {method} {path} (HTTP {error.code}): {detail}",
            ) from None


def post_rajtigo(base_url, path, body, token):
    request = urllib.request.Request(
        base_url + path,
        data=json.dumps(body).encode(),
        headers={
            "Authorization": f"Bearer {token}",
            "Content-Type": "application/json",
        },
        method="POST",
    )
    try:
        with urllib.request.urlopen(request, timeout=20) as response:
            content = response.read()
            return None if not content else json.loads(content)
    except urllib.error.HTTPError as error:
        detail = error.read().decode(errors="replace")
        raise RuntimeError(
            f"Rajtigo rejected {path} (HTTP {error.code}): {detail}"
        ) from None


def post_rajtigo_if_missing(base_url, path, body, token, conflict_reason):
    try:
        return post_rajtigo(base_url, path, body, token)
    except RuntimeError as error:
        if "(HTTP 409):" not in str(error) or conflict_reason not in str(error):
            raise
        print(f"Reusing existing Rajtigo resource at {path}.")


def main():
    if len(sys.argv) != 2 or "@" not in sys.argv[1]:
        raise RuntimeError("Usage: just register-admin <new-email>")
    email = sys.argv[1]
    password = getpass.getpass("New account password (12+ characters): ")
    confirmation = getpass.getpass("Confirm password: ")
    if password != confirmation:
        raise RuntimeError("Passwords do not match.")
    if not 12 <= len(password) <= 128:
        raise RuntimeError("Password must contain 12 to 128 characters.")

    app_url = os.environ.get(
        "FOOD_MANAGER_URL",
        f"http://localhost:{configured_port('APP_PORT', 8081)}",
    )
    client = FoodManagerClient(app_url)
    csrf = client.request("GET", "/api/v1/auth/csrf")
    csrf_token = csrf.get("csrfToken")
    csrf_header = csrf.get("headerName")
    if not csrf_token or not csrf_header:
        raise RuntimeError("Food Manager did not return a CSRF token.")
    headers = {csrf_header: csrf_token}

    user_id = None
    try:
        registration = client.request(
            "POST",
            "/api/v1/auth/register",
            {"email": email, "password": password},
            headers,
        )
        user_id = str(uuid.UUID(registration["id"]))
    except ApiError as error:
        detail = error.detail.lower()
        email_conflict = error.status == 409 or (
            "email" in detail
            and any(word in detail for word in ("already", "exists", "duplicate", "registered"))
        )
        if not email_conflict:
            raise
        answer = input(
            "This email is already registered. Continue admin setup for this account? [y/N] "
        )
        if answer.strip().lower() not in ("y", "yes"):
            raise RuntimeError("Stopped; the existing account was not changed.") from None

    login = client.request(
        "POST",
        "/api/v1/auth/login",
        {"email": email, "password": password},
        headers,
    )
    login_user_id = str(uuid.UUID(login["id"]))
    if user_id is not None and login_user_id != user_id:
        raise RuntimeError("Registration and login returned different user IDs.")
    user_id = login_user_id
    token = next(
        (cookie.value for cookie in client.cookies if cookie.name == "FOOD_MANAGER_AUTH"),
        None,
    )
    if not token or jwt_subject(token) != user_id:
        raise RuntimeError("Login did not return a valid token for the new account.")

    subprocess.run(
        [
            "podman",
            "compose",
            "run",
            "--build",
            "--rm",
            "rajtigo-cli",
            f"app/runMain org.aulune.rajtigo.Cli {user_id} food_manager",
        ],
        cwd=ROOT,
        check=True,
    )

    rajtigo_url = f"http://localhost:{configured_port('RAJTIGO_PORT', 8090)}/v1"
    post_rajtigo_if_missing(
        rajtigo_url,
        "/permissions",
        {
            "namespace": NAMESPACE,
            "name": "manage_catalog",
            "description": "Manage the Food Manager catalog.",
            "resource_types": [],
        },
        token,
        '"reason":"PERMISSION_ALREADY_EXISTS"',
    )
    post_rajtigo_if_missing(
        rajtigo_url,
        "/roles",
        {
            "namespace": NAMESPACE,
            "name": "catalog_admin",
            "description": "Manage the Food Manager catalog.",
            "permissions": [PERMISSION],
            "resource_types": [],
        },
        token,
        '"reason":"ROLE_ALREADY_EXISTS"',
    )
    post_rajtigo(
        rajtigo_url,
        "/grants",
        {"user": user_id, "role": ROLE, "resource": None},
        token,
    )
    print(f"Created catalog-admin account {email} ({user_id}).")


if __name__ == "__main__":
    try:
        main()
    except (RuntimeError, subprocess.CalledProcessError, urllib.error.URLError) as error:
        print(str(error), file=sys.stderr)
        sys.exit(1)

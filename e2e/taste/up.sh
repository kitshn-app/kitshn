#!/usr/bin/env bash
# Start a fresh Tandoor for Taste (Tandoor compatibility tests), wait until it answers and
# seed a user "taste" / "taste" with its own space.
#
#   ./up.sh            # vabene1111/recipes:latest
#   ./up.sh 2.6.15     # any image tag
#
# Afterwards run `./gradlew :shared:taste` from the repo root.

set -euo pipefail
cd "$(dirname "$0")"

export TANDOOR_VERSION="${1:-${TANDOOR_VERSION:-latest}}"
export TASTE_PORT="${TASTE_PORT:-8090}"
url="http://localhost:${TASTE_PORT}"

echo "Starting Tandoor ${TANDOOR_VERSION} on ${url}"
docker compose down -v --remove-orphans >/dev/null 2>&1 || true
docker compose pull --quiet tandoor
docker compose up -d

# Tandoor runs its migrations on boot; /api/ answers 403 (not 502) once it's up.
for _ in $(seq 1 150); do
    code=$(curl -s -o /dev/null -w '%{http_code}' "${url}/api/" || true)
    if [[ "$code" == "403" || "$code" == "200" ]]; then break; fi
    sleep 2
done
if [[ "$code" != "403" && "$code" != "200" ]]; then
    echo "Tandoor did not come up (last status: ${code})" >&2
    docker compose logs --tail=80 tandoor >&2
    exit 1
fi

docker compose exec -T tandoor /opt/recipes/venv/bin/python /opt/recipes/manage.py shell <<'PY'
from django.contrib.auth import get_user_model
from django.contrib.auth.models import Group
from cookbook.models import Space, UserSpace

U = get_user_model()
u, _ = U.objects.get_or_create(username="taste", defaults={"email": "taste@example.com"})
u.set_password("taste")
u.save()

s, _ = Space.objects.get_or_create(name="taste", defaults={"created_by": u})
us, _ = UserSpace.objects.get_or_create(user=u, space=s, defaults={"active": True})
us.active = True
us.save()
for name in ("admin", "user"):
    try:
        us.groups.add(Group.objects.get(name=name))
    except Group.DoesNotExist:
        pass

# second (inactive) space to test space switching
s2, _ = Space.objects.get_or_create(name="taste-second", defaults={"created_by": u})
us2, _ = UserSpace.objects.get_or_create(user=u, space=s2, defaults={"active": False})
for name in ("admin", "user"):
    try:
        us2.groups.add(Group.objects.get(name=name))
    except Group.DoesNotExist:
        pass
PY

version=$(docker compose exec -T tandoor sh -c "grep -o 'TANDOOR_VERSION = \"[^\"]*' /opt/recipes/cookbook/version_info.py | cut -d'\"' -f2" || true)
echo "Tandoor ${version:-?} ready at ${url} (user: taste / taste)"

# let CI steps refer to the resolved version (e.g. "latest" -> "2.7.11")
if [[ -n "${GITHUB_OUTPUT:-}" ]]; then
    echo "version=${version:-${TANDOOR_VERSION}}" >> "$GITHUB_OUTPUT"
fi

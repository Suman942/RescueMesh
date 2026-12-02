import argparse
from datetime import UTC, datetime, timedelta
from secrets import token_urlsafe
from uuid import UUID, uuid4

from sqlalchemy import insert

from rescuemesh.database import create_database_engine, database_url
from rescuemesh.device_credentials import digest
from rescuemesh.models import enrollment_invites


def main() -> None:
    parser = argparse.ArgumentParser(description="Create a single-use device enrollment invitation.")
    parser.add_argument("realm_id", type=UUID)
    args = parser.parse_args()
    token = token_urlsafe(32)
    engine = create_database_engine(database_url())
    try:
        with engine.begin() as conn:
            conn.execute(insert(enrollment_invites).values(
                id=uuid4(), token_hash=digest(token), realm_id=args.realm_id,
                expires_at=datetime.now(UTC) + timedelta(hours=24),
            ))
    finally:
        engine.dispose()
    print(token)


if __name__ == "__main__":
    main()

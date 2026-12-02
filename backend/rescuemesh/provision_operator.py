import argparse
from uuid import UUID, uuid4

from sqlalchemy import insert
from sqlalchemy.exc import IntegrityError

from rescuemesh.database import create_database_engine, database_url
from rescuemesh.operator_auth import OidcSettings
from rescuemesh.operator_models import operators, users


def main() -> None:
    parser = argparse.ArgumentParser(description="Provision an operator for the configured OIDC issuer.")
    parser.add_argument("subject", help="OIDC subject claim for this client")
    parser.add_argument("realm_id", type=UUID)
    parser.add_argument("role", choices=["viewer", "operator", "admin"])
    args = parser.parse_args()
    if not 1 <= len(args.subject) <= 255 or any(not 33 <= ord(c) <= 126 for c in args.subject):
        parser.error("Supply a valid OIDC subject.")
    config = OidcSettings.from_environment()
    if config is None:
        parser.error("Configure the OIDC provider before provisioning an operator.")
    user_id = uuid4()
    engine = create_database_engine(database_url())
    try:
        with engine.begin() as conn:
            conn.execute(insert(users).values(id=user_id, issuer=config.issuer, subject=args.subject))
            conn.execute(insert(operators).values(user_id=user_id, realm_id=args.realm_id, role=args.role))
    except IntegrityError:
        parser.exit(1, "This OIDC identity is already provisioned.\n")
    finally:
        engine.dispose()
    print(user_id)


if __name__ == "__main__":
    main()

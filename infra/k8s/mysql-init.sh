# Sourced by the official MySQL entrypoint. Keep strict mode local to this script.
(
set -e
for service in account transaction payment; do
  case "$service" in
    account) password="$ACCOUNT_PASSWORD" ;;
    transaction) password="$TRANSACTION_PASSWORD" ;;
    payment) password="$PAYMENT_PASSWORD" ;;
  esac
  case "$password" in ''|*[!a-f0-9]*) echo "Expected generated hex passwords" >&2; exit 1;; esac
  docker_process_sql --database=mysql <<SQL
CREATE DATABASE IF NOT EXISTS ${service}_db;
CREATE USER IF NOT EXISTS '$service'@'%' IDENTIFIED BY '$password';
GRANT ALL PRIVILEGES ON ${service}_db.* TO '$service'@'%';
SQL
done
)

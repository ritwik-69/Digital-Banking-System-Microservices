#!/bin/sh
set -eu
for service in account transaction payment; do
  case "$service" in
    account) password="$ACCOUNT_PASSWORD" ;;
    transaction) password="$TRANSACTION_PASSWORD" ;;
    payment) password="$PAYMENT_PASSWORD" ;;
  esac
  case "$password" in ''|*[!a-f0-9]*) echo "Expected generated hex passwords" >&2; exit 1;; esac
  MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot <<SQL
CREATE DATABASE IF NOT EXISTS ${service}_db;
CREATE USER IF NOT EXISTS '$service'@'%' IDENTIFIED BY '$password';
GRANT ALL PRIVILEGES ON ${service}_db.* TO '$service'@'%';
SQL
done

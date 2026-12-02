#!/usr/bin/env bash
# VulnArk MySQL 在线热备份脚本（含完整性校验与自动过期清理）
#
# 用法：
#   ./scripts/backup_mysql.sh
#   BACKUP_DIR=/var/backups/vulnark RETENTION_DAYS=30 ./scripts/backup_mysql.sh
#
# 建议生产机定时任务（每天凌晨 03:00 执行）：
#   0 3 * * * cd /path/to/VulnArk && ./scripts/backup_mysql.sh >> /var/log/vulnark-backup.log 2>&1
#
# 恢复示例：
#   gunzip -c backups/mysql/vulnark_YYYYMMDD_HHMMSS.sql.gz | \
#     docker compose exec -T mysql sh -c 'exec mysql -uroot -p"$MYSQL_ROOT_PASSWORD" vulnark'

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
BACKUP_DIR="${BACKUP_DIR:-${PROJECT_DIR}/backups/mysql}"
RETENTION_DAYS="${RETENTION_DAYS:-14}"
TIMESTAMP="$(date +%Y%m%d_%H%M%S)"
TMP_FILE="${BACKUP_DIR}/.vulnark_${TIMESTAMP}.sql.gz.tmp"
OUT_FILE="${BACKUP_DIR}/vulnark_${TIMESTAMP}.sql.gz"

mkdir -p "${BACKUP_DIR}"
cd "${PROJECT_DIR}"

echo "[$(date '+%F %T')] 开始备份 VulnArk MySQL -> ${OUT_FILE}"

docker compose exec -T mysql sh -c \
  'exec mysqldump --single-transaction --quick --routines --triggers --default-character-set=utf8mb4 -uroot -p"$MYSQL_ROOT_PASSWORD" vulnark' \
  | gzip -6 > "${TMP_FILE}"

# 校验压缩包完整且非空
if [ ! -s "${TMP_FILE}" ] || ! gzip -t "${TMP_FILE}"; then
  rm -f "${TMP_FILE}"
  echo "[$(date '+%F %T')] 备份校验失败，已清理临时文件" >&2
  exit 1
fi

mv "${TMP_FILE}" "${OUT_FILE}"
SIZE="$(du -h "${OUT_FILE}" | awk '{print $1}')"
echo "[$(date '+%F %T')] 备份成功：${OUT_FILE} (${SIZE})"

# 清理超过保留天数的历史备份
if [[ "${RETENTION_DAYS}" =~ ^[0-9]+$ ]] && [ "${RETENTION_DAYS}" -gt 0 ]; then
  DELETED="$(find "${BACKUP_DIR}" -maxdepth 1 -type f -name 'vulnark_*.sql.gz' -mtime +"${RETENTION_DAYS}" -print -delete | wc -l)"
  if [ "${DELETED}" -gt 0 ]; then
    echo "[$(date '+%F %T')] 已清理 ${DELETED} 份超过 ${RETENTION_DAYS} 天的旧备份"
  fi
fi

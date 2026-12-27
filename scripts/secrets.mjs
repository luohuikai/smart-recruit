// 大模型密钥文件 backend/secrets.env 的读取，和 agent-service 启动时读的是同一个文件、同一个规则：
// 文件里写了的以文件为准，没写的（或没有这个文件时）才用同名环境变量。
//
// 用法：import { loadSecrets } from './secrets.mjs';
//       const secrets = loadSecrets();          // 一个像 process.env 的对象：环境变量 + 文件里覆盖的那几项
//       secrets.LLM_API_KEY
// 环境变量 SECRETS_FILE 可以指定别的文件位置（指向不存在的文件 = 没有文件，服务就走本地规则降级）。
// 返回的对象里有 Key，不要整个打印出来。
import { existsSync, readFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '..');
// 和 agent-service 的 SecretsFile.KEYS 一致：只认大模型相关的变量
export const SECRET_KEYS = [
  'LLM_API_KEY', 'LLM_BASE_URL', 'LLM_MODEL', 'LLM_EXTRA_BODY',
  'EMBEDDING_API_KEY', 'EMBEDDING_BASE_URL', 'EMBEDDING_MODEL',
];

/** 解析文件内容：每行 KEY=VALUE，值原样写在 = 后面（不要加引号），# 开头的行是注释 */
export function parseSecrets(text) {
  const values = {};
  for (const line of text.split(/\r?\n/)) {
    const trimmed = line.trim();
    if (!trimmed || trimmed.startsWith('#')) continue;
    const separator = trimmed.indexOf('=');
    if (separator <= 0) continue;
    const key = trimmed.slice(0, separator).trim();
    if (SECRET_KEYS.includes(key)) values[key] = trimmed.slice(separator + 1).trim();
  }
  return values;
}

export function loadSecrets(env = process.env) {
  const file = env.SECRETS_FILE && env.SECRETS_FILE.trim() ? env.SECRETS_FILE : resolve(ROOT, 'backend', 'secrets.env');
  const merged = { ...env };
  if (existsSync(file)) Object.assign(merged, parseSecrets(readFileSync(file, 'utf8')));
  return merged;
}

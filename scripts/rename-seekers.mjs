// 把批量生成的 70 位演示求职者（用户 id 100–169）从“张三、李四、王五……”改成互不重名的名字，
// 并把 sql/expand_dataset.sql 里对应的行一起改掉，保证“重新执行 SQL”和“现在的库”一致。
//
// 名字写死在下面的 NEW_NAMES 里（按性别取名，以三个字为主，留一部分两个字的），不是每次随机生成：
// 这个脚本可以重复执行，每次结果都一样；库和 SQL 文件改到一半中断了，再跑一次就能补齐。
//
// 改动范围（只动这 70 位演示账号，其它用户的数据不碰）：
//   sys_user.nickname        账号昵称
//   seeker_profile.real_name 档案里的真实姓名
//   resume.file_name          简历文件名（简历-姓名.txt）
//   resume.parsed_json $.name 解析结果里的姓名
//   sys_user.password         旧版数据集里这 70 位的密码哈希抄错了几位，谁都登录不上；改成和 seeker01 一样的（密码 123456）
// 简历原文里本来就不含姓名，通知、评价等其它表也没有写死这些名字，所以不需要跟着改。
//
// 用法：node scripts/rename-seekers.mjs            改库 + 改 SQL 文件
//       node scripts/rename-seekers.mjs --check    只检查现状，什么都不改
// 数据库连接默认和 backend 各服务的一样（root/123456），也可以用环境变量 MYSQL_USER / MYSQL_PASSWORD / MYSQL_DATABASE 覆盖。
import { spawnSync } from 'node:child_process';
import { readFileSync, writeFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const SQL_FILE = resolve(ROOT, 'sql', 'expand_dataset.sql');
const DB = { user: process.env.MYSQL_USER || 'root', password: process.env.MYSQL_PASSWORD || '123456', database: process.env.MYSQL_DATABASE || 'smart_recruit' };
const CHECK_ONLY = process.argv.includes('--check');

// 用户 id → 新名字。男女是按库里 seeker_profile.gender 现有的取值定的
const NEW_NAMES = {
  100: '周泽宇', 101: '林嘉树', 102: '苏晴', 103: '陈屿', 104: '郑亦凡', 105: '何雨桐', 106: '徐皓轩', 107: '高铭泽', 108: '沈悦', 109: '罗毅',
  110: '梁俊驰', 111: '许诗涵', 112: '宋鸿飞', 113: '唐启铭', 114: '韩晓萱', 115: '冯奕辰', 116: '曹阳', 117: '谢静姝', 118: '董浩铖', 119: '袁睿哲',
  120: '邓琳', 121: '崔明远', 122: '石磊', 123: '姚梦洁', 124: '卢冠廷', 125: '龚雅雯', 126: '程一鸣', 127: '魏子昂', 128: '蒋牧之', 129: '欧阳雪',
  130: '段宇轩', 131: '任远', 132: '沈立诚', 133: '吕薇', 134: '苏正昊', 135: '潘立言', 136: '杜文博', 137: '侯凯', 138: '白若曦', 139: '温子墨',
  140: '康泓毅', 141: '秦语嫣', 142: '尹浩淼', 143: '郝斌', 144: '顾清妍', 145: '傅嘉铭', 146: '齐天佑', 147: '乔娜', 148: '施骏韬', 149: '范鑫',
  150: '柳婉清', 151: '钟振宇', 152: '汪卓然', 153: '金晟睿', 154: '江莹', 155: '廖永康', 156: '童梓琳', 157: '贺岩', 158: '鲁英杰', 159: '闵嘉怡',
  160: '常竣凯', 161: '岑雪', 162: '展鹏', 163: '荣浩宇', 164: '邹瑾瑜', 165: '喻泽民', 166: '甄悦宁', 167: '岳晨曦', 168: '骆依依', 169: '游子杰'
};

// 名字里不能出现的字符：只允许 2~4 个汉字
const NAME_PATTERN = /^[\u4e00-\u9fa5]{2,4}$/;

function mysql(args, input) {
  const run = spawnSync('mysql', ['-u' + DB.user, '-p' + DB.password, '--default-character-set=utf8mb4', '-N', '-r', ...args], { input, encoding: 'utf8' });
  if (run.error) throw new Error('找不到 mysql 命令，请确认 MySQL 的 bin 目录在 PATH 里：' + run.error.message);
  // 命令行里带密码时 mysql 会在 stderr 打一行警告，不影响结果；真正的错误会让退出码非 0
  if (run.status !== 0) throw new Error('mysql 执行失败：' + run.stderr.trim());
  return run.stdout;
}
const q = (text) => "'" + String(text).replaceAll('\\', '\\\\').replaceAll("'", "''") + "'";

// ---------------------------------------------------------------- 自检：新名字本身没有重复，也没有撞上别人
function checkNames(existing) {
  const problems = [];
  const seen = new Map();
  for (const [id, name] of Object.entries(NEW_NAMES)) {
    if (!NAME_PATTERN.test(name)) problems.push(`id ${id} 的名字「${name}」不是 2~4 个汉字`);
    if (seen.has(name)) problems.push(`「${name}」重复：id ${seen.get(name)} 和 id ${id}`);
    seen.set(name, Number(id));
    // 不在这 70 位里的用户（演示 HR、管理员、手工建的求职者）已经在用这个名字
    const owner = existing.get(name);
    if (owner && !NEW_NAMES[owner]) problems.push(`「${name}」已经被用户 id ${owner} 使用`);
  }
  if (Object.keys(NEW_NAMES).length !== 70) problems.push(`NEW_NAMES 应有 70 个名字，现在是 ${Object.keys(NEW_NAMES).length} 个`);
  return problems;
}

// ---------------------------------------------------------------- 读现状
const rows = mysql(['-e', `SELECT u.id, u.nickname, p.gender FROM ${DB.database}.sys_user u LEFT JOIN ${DB.database}.seeker_profile p ON p.user_id = u.id ORDER BY u.id`])
  .split(/\r?\n/).filter(Boolean).map((line) => line.split('\t'));
const allUsers = new Map(rows.map(([id, nickname]) => [Number(id), nickname]));
const genderOf = new Map(rows.map(([id, , gender]) => [Number(id), gender]));
const existing = new Map();
for (const [id, nickname] of allUsers) if (!existing.has(nickname)) existing.set(nickname, id);

const generated = [...allUsers.keys()].filter((id) => id in NEW_NAMES);
if (generated.length === 0) {
  console.log('库里没有 id 100–169 的演示求职者，不需要改。');
  process.exit(0);
}

// 新名字里哪些是给女生取的，只用来和库里的性别对一下（对不上也只是提醒，不影响执行）
const FEMALE_NAME_IDS = new Set([102, 105, 108, 111, 114, 117, 120, 123, 125, 129, 133, 138, 141, 144, 147, 150, 154, 156, 159, 161, 164, 166, 168]);

// 顺手核对一遍性别：新名字是按写脚本时库里的性别取的，要是后来改过，这里提醒一下
const genderNotes = [];
for (const id of generated) {
  const g = genderOf.get(id);
  const female = FEMALE_NAME_IDS.has(Number(id));
  if (g === '女' && !female) genderNotes.push(`id ${id}「${NEW_NAMES[id]}」库里是女生`);
  if (g === '男' && female) genderNotes.push(`id ${id}「${NEW_NAMES[id]}」库里是男生`);
}

const problems = checkNames(existing);
if (problems.length) {
  console.log('新名字有问题，先改正脚本再执行：');
  problems.forEach((p) => console.log('  - ' + p));
  process.exit(1);
}
if (genderNotes.length) console.log('提醒（不影响执行，只是名字和性别对不上）：\n  ' + genderNotes.join('\n  '));

const pending = generated.filter((id) => allUsers.get(id) !== NEW_NAMES[id]);
const pendingNames = new Set(pending.map((id) => allUsers.get(id)));
console.log(`演示求职者 ${generated.length} 位，其中 ${pending.length} 位还是旧名字（旧名字共 ${pendingNames.size} 种：${[...pendingNames].join('、')}）`);

// 正确的密码哈希直接取库里 seeker01 的，不在脚本里再抄一份
const GOOD_HASH = mysql(['-e', `SELECT password FROM ${DB.database}.sys_user WHERE username = 'seeker01'`]).trim();
const ID_RANGE = `id BETWEEN ${Math.min(...Object.keys(NEW_NAMES).map(Number))} AND ${Math.max(...Object.keys(NEW_NAMES).map(Number))} AND role = 'SEEKER'`;
const badHashCount = () => (GOOD_HASH
  ? mysql(['-e', `SELECT COUNT(*) FROM ${DB.database}.sys_user WHERE ${ID_RANGE} AND password <> ${q(GOOD_HASH)}`]).trim()
  : '0');
const badHash = badHashCount();
console.log(GOOD_HASH
  ? `密码哈希不对、登录不上的演示求职者：${badHash} 位`
  : '库里没有 seeker01，没法核对这 70 位的密码哈希（跳过）');

// ---------------------------------------------------------------- 改 SQL 文件：按行找到这 70 位的记录，把名字换掉
function patchSqlFile() {
  const before = readFileSync(SQL_FILE, 'utf8');
  const eol = before.includes('\r\n') ? '\r\n' : '\n';
  let changed = 0;
  const after = before.split(eol).map((line) => {
    const rename = (id, oldName, next) => {
      if (!(id in NEW_NAMES) || next === NEW_NAMES[id]) return line;
      changed++;
      return line.replace(oldName, NEW_NAMES[id]);
    };
    let m = line.match(/^\((\d+), 'seeker\1', '[^']*', 'SEEKER', '([^']*)', /);
    if (m) return rename(m[1], `'${m[2]}'`, m[2]);
    m = line.match(/^\((\d+), (\d+), '([^']*)', '(?:男|女)', /);
    if (m && m[1] === m[2]) return rename(m[2], `'${m[3]}'`, m[3]);
    m = line.match(/^\((\d+), (\d+), '简历-([^']*)\.txt', 'txt', /);
    if (m) {
      const id = Number(m[2]);
      if (!(id in NEW_NAMES) || m[3] === NEW_NAMES[id]) return line;
      const name = NEW_NAMES[id];
      changed++;
      // 文件名和解析结果里的姓名在同一行
      return line.replace(`'简历-${m[3]}.txt'`, `'简历-${name}.txt'`).replace(`\\"name\\":\\"${m[3]}\\"`, `\\"name\\":\\"${name}\\"`);
    }
    return line;
  }).join(eol);
  if (changed && !CHECK_ONLY) writeFileSync(SQL_FILE, after, 'utf8');
  return changed;
}

const sqlChanges = patchSqlFile();
console.log(`${CHECK_ONLY ? '需要改' : '已改'} sql/expand_dataset.sql 里 ${sqlChanges} 处名字`);
if (CHECK_ONLY) process.exit(0);

// ---------------------------------------------------------------- 改库：一个事务里全部改完
const statements = ['START TRANSACTION;'];
for (const id of pending) {
  const name = NEW_NAMES[id];
  statements.push(`UPDATE sys_user SET nickname = ${q(name)} WHERE id = ${Number(id)} AND role = 'SEEKER';`);
  statements.push(`UPDATE seeker_profile SET real_name = ${q(name)} WHERE user_id = ${Number(id)};`);
  statements.push(`UPDATE resume SET file_name = ${q('简历-' + name + '.txt')}, parsed_json = JSON_SET(parsed_json, '$.name', ${q(name)}) WHERE seeker_id = ${Number(id)};`);
}
if (GOOD_HASH && badHash !== '0') statements.push(`UPDATE sys_user SET password = ${q(GOOD_HASH)} WHERE ${ID_RANGE} AND password <> ${q(GOOD_HASH)};`);
statements.push('COMMIT;');
mysql([DB.database], statements.join('\n'));

// ---------------------------------------------------------------- 核对
const verify = mysql(['-e', `SELECT COUNT(*) FROM ${DB.database}.sys_user u WHERE u.role = 'SEEKER' AND u.id BETWEEN 100 AND 169 AND u.nickname <> (SELECT p.real_name FROM ${DB.database}.seeker_profile p WHERE p.user_id = u.id)`]).trim();
const dup = mysql(['-e', `SELECT COUNT(*) FROM (SELECT nickname FROM ${DB.database}.sys_user WHERE role = 'SEEKER' GROUP BY nickname HAVING COUNT(*) > 1) t`]).trim();
const resumeLeft = mysql(['-e', `SELECT COUNT(*) FROM ${DB.database}.resume r JOIN ${DB.database}.sys_user u ON u.id = r.seeker_id WHERE u.id BETWEEN 100 AND 169 AND (r.file_name <> CONCAT('简历-', u.nickname, '.txt') OR JSON_UNQUOTE(JSON_EXTRACT(r.parsed_json, '$.name')) <> u.nickname)`]).trim();
const total = mysql(['-e', `SELECT COUNT(DISTINCT nickname) FROM ${DB.database}.sys_user WHERE role = 'SEEKER'`]).trim();
const hashLeft = badHashCount();
console.log(`昵称和档案姓名不一致的演示求职者：${verify} 位`);
console.log(`求职者里重名的名字：${dup} 种（72 位求职者共 ${total} 个不同的名字）`);
console.log(`简历文件名 / 解析结果里的姓名没对上的：${resumeLeft} 份`);
console.log(`密码哈希还不对的演示求职者：${hashLeft} 位`);
if (verify !== '0' || dup !== '0' || resumeLeft !== '0' || hashLeft !== '0') process.exit(1);

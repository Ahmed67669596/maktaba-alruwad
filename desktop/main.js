const { app, BrowserWindow, ipcMain, shell } = require('electron');
const path = require('path'), fs = require('fs'), https = require('https');

const cacheDir = () => { const d = path.join(app.getPath('userData'), 'downloads'); fs.mkdirSync(d, { recursive: true }); return d; };
const safe = s => s.replace(/[\\/:*?"<>|]/g, '_').slice(0, 120);

function download(url, dest, onProgress, redirects = 0) {
  return new Promise((resolve, reject) => {
    https.get(url, { headers: { 'User-Agent': 'Mozilla/5.0' } }, res => {
      if ([301, 302, 303, 307, 308].includes(res.statusCode) && res.headers.location && redirects < 8) {
        res.resume(); return resolve(download(res.headers.location, dest, onProgress, redirects + 1));
      }
      if (res.statusCode !== 200) { res.resume(); return reject(new Error('HTTP ' + res.statusCode)); }
      const total = parseInt(res.headers['content-length'] || '0', 10);
      let got = 0; const tmp = dest + '.part'; const out = fs.createWriteStream(tmp);
      res.on('data', c => { got += c.length; if (total) onProgress(got / total); });
      res.pipe(out);
      out.on('finish', () => out.close(() => { fs.renameSync(tmp, dest); resolve(dest); }));
      out.on('error', reject); res.on('error', reject);
    }).on('error', reject);
  });
}

ipcMain.handle('file:ensure', async (e, item) => {
  const ext = path.extname(item.name) || '';
  const dest = path.join(cacheDir(), safe(item.id) + ext);
  if (fs.existsSync(dest) && fs.statSync(dest).size > 0) return { path: dest, cached: true };
  const url = `https://drive.usercontent.google.com/download?id=${encodeURIComponent(item.id)}&export=download&confirm=t`;
  await download(url, dest, p => e.sender.send('file:progress', { id: item.id, p }));
  // validate PDF magic
  if (ext.toLowerCase() === '.pdf') {
    const fd = fs.openSync(dest, 'r'); const buf = Buffer.alloc(4); fs.readSync(fd, buf, 0, 4, 0); fs.closeSync(fd);
    if (buf.toString() !== '%PDF') { fs.unlinkSync(dest); throw new Error('الملف المنزّل ليس PDF صالحاً، حاول مرة أخرى'); }
  }
  return { path: dest, cached: false };
});
ipcMain.handle('file:cached', (e, ids) => ids.filter(id => fs.readdirSync(cacheDir()).some(f => f.startsWith(safe(id) + '.'))));
ipcMain.handle('file:openExternal', (e, p) => shell.openPath(p));

app.whenReady().then(() => {
  const win = new BrowserWindow({
    width: 1280, height: 800, minWidth: 900, minHeight: 600,
    title: 'مكتبة الروّاد', backgroundColor: '#071a24',
    icon: path.join(__dirname, 'src', 'logo.png'),
    webPreferences: { preload: path.join(__dirname, 'preload.js'), contextIsolation: true, nodeIntegration: false }
  });
  win.setMenuBarVisibility(false);
  win.loadFile(path.join(__dirname, 'src', 'index.html'));
});
app.on('window-all-closed', () => app.quit());

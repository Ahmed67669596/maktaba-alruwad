const { contextBridge, ipcRenderer } = require('electron');
contextBridge.exposeInMainWorld('api', {
  ensureFile: item => ipcRenderer.invoke('file:ensure', item),
  cachedIds: ids => ipcRenderer.invoke('file:cached', ids),
  openExternal: p => ipcRenderer.invoke('file:openExternal', p),
  onProgress: cb => ipcRenderer.on('file:progress', (e, d) => cb(d))
});

export interface LoadingAnimation {
  name: string;
  image: Blob;
  still: Blob;
}

const store = 'animation';

async function access<T>(mode: IDBTransactionMode, request: (table: IDBObjectStore) => IDBRequest<T>): Promise<T> {
  const db = await new Promise<IDBDatabase>((resolve, reject) => {
    const open = indexedDB.open('tml-launch-art', 1);
    open.onupgradeneeded = () => open.result.createObjectStore(store);
    open.onsuccess = () => resolve(open.result);
    open.onerror = () => reject(open.error);
  });
  try {
    return await new Promise<T>((resolve, reject) => {
      const tx = db.transaction(store, mode);
      const operation = request(tx.objectStore(store));
      tx.oncomplete = () => resolve(operation.result);
      tx.onabort = () => reject(tx.error);
    });
  } finally {
    db.close();
  }
}

export type ArtworkSlot = 'selected' | 'background';

export class ArtworkInputError extends Error {}

export function readAnimation(slot: ArtworkSlot = 'selected'): Promise<LoadingAnimation | undefined> {
  return access('readonly', (table) => table.get(slot));
}

export async function saveAnimation(file?: File, slot: ArtworkSlot = 'selected') {
  if (!file) {
    await access('readwrite', (table) => table.delete(slot));
  } else {
    if (file.size > 32 * 1024 * 1024) throw new ArtworkInputError('文件不能超过 32 MiB');
    const bytes = new Uint8Array(await file.slice(0, 12).arrayBuffer());
    const sig = String.fromCharCode(...bytes);
    const gif = sig.startsWith('GIF87a') || sig.startsWith('GIF89a');
    const webp = sig.startsWith('RIFF') && sig.slice(8) === 'WEBP';
    const mp4 = sig.slice(4, 8) === 'ftyp' && (file.type === 'video/mp4' || /\.mp4$/i.test(file.name));
    const png = slot === 'background' && sig.startsWith('\x89PNG\r\n\x1a\n');
    const jpeg = slot === 'background' && bytes[0] === 255 && bytes[1] === 216 && bytes[2] === 255;
    if (!gif && !webp && !mp4 && !png && !jpeg)
      throw new ArtworkInputError(slot === 'background' ? '请选择支持的背景文件' : '请选择 GIF、WebP 或 MP4 文件');
    const type = mp4 ? 'video/mp4' : gif ? 'image/gif' : png ? 'image/png' : jpeg ? 'image/jpeg' : 'image/webp';
    const image = file.slice(0, file.size, type);
    const url = URL.createObjectURL(image);
    const media = mp4 ? document.createElement('video') : new Image();
    try {
      if (media instanceof HTMLVideoElement) {
        media.muted = true;
        media.playsInline = true;
        await new Promise<void>((resolve, reject) => {
          media.onloadeddata = () => resolve();
          media.onerror = () => reject(media.error);
          media.src = url;
          media.load();
        });
      } else {
        media.src = url;
        await media.decode();
      }
      const width = media instanceof HTMLVideoElement ? media.videoWidth : media.naturalWidth;
      const height = media instanceof HTMLVideoElement ? media.videoHeight : media.naturalHeight;
      if (!width || !height) throw new ArtworkInputError('无法读取图片');
      const canvas = document.createElement('canvas');
      const scale = Math.min(1, (slot === 'background' ? 1600 : 256) / Math.max(width, height));
      canvas.width = Math.max(1, Math.round(width * scale));
      canvas.height = Math.max(1, Math.round(height * scale));
      canvas.getContext('2d')!.drawImage(media, 0, 0, canvas.width, canvas.height);
      const still = await new Promise<Blob>((resolve, reject) =>
        canvas.toBlob((blob) => blob ? resolve(blob) : reject(new ArtworkInputError('无法读取图片'))));
      await access('readwrite', (table) => table.put({ name: file.name, image, still }, slot));
    } finally {
      if (media instanceof HTMLVideoElement) {
        media.removeAttribute('src');
        media.load();
      }
      URL.revokeObjectURL(url);
    }
  }
  window.dispatchEvent(new Event(slot === 'background' ? 'launcher:loading-background' : 'launcher:loading-animation'));
}

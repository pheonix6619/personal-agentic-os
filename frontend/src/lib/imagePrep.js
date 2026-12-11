/**
 * Client-side Web Canvas image pre-compression so 12MP phone photos shrink before upload,
 * protecting the 1 GB OCI server and staying well below NVIDIA NIM's ~180 KB 413 threshold.
 */
export async function compressImageForUpload(file, maxEdge = 1536, targetBytes = 150 * 1024) {
  if (!file.type.startsWith('image/')) {
    throw new Error('Selected file is not an image');
  }

  // Leave small GIFs untouched if already under targetBytes
  if (file.type === 'image/gif' && file.size <= targetBytes) {
    return file;
  }

  const bitmap = await createImageBitmap(file);
  try {
    const scale = Math.min(1, maxEdge / Math.max(bitmap.width, bitmap.height));
    const targetW = Math.max(1, Math.round(bitmap.width * scale));
    const targetH = Math.max(1, Math.round(bitmap.height * scale));

    const canvas = document.createElement('canvas');
    canvas.width = targetW;
    canvas.height = targetH;
    const ctx = canvas.getContext('2d');
    ctx.fillStyle = '#ffffff';
    ctx.fillRect(0, 0, targetW, targetH);
    ctx.drawImage(bitmap, 0, 0, targetW, targetH);

    for (const quality of [0.82, 0.72, 0.62, 0.5]) {
      const blob = await new Promise((resolve) => canvas.toBlob(resolve, 'image/jpeg', quality));
      if (blob && (blob.size <= targetBytes || quality === 0.5)) {
        const baseName = file.name.replace(/\.[^.]+$/, '') || 'photo';
        return new File([blob], `${baseName}.jpg`, { type: 'image/jpeg' });
      }
    }
    return file;
  } finally {
    bitmap.close();
  }
}

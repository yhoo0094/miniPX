const MAX_PIXELS = 4_000_000;   // 글자가 뭉개지지 않으면서 업로드 제한(10MB)에 여유가 있는 크기
const MIN_LONG_SIDE = 1600;   // 이보다 작으면 AI가 작은 글자를 잘못 읽기 쉬워 키워서 보낸다
const MAX_ENLARGE = 4;

/** 브라우저가 읽을 수 있는 이미지를 JPEG로 변환한다(width, height는 원본 크기). 다시 그리므로 사진의 위치정보 같은 부가정보는 빠진다. */
export async function convertToJpeg(file: Blob): Promise<{ blob: Blob; width: number; height: number }> {
  const bitmap = await createImageBitmap(file);
  const { width, height } = bitmap;
  const enlarge = Math.min(MAX_ENLARGE, Math.max(1, MIN_LONG_SIDE / Math.max(width, height)));
  const scale = Math.min(enlarge, Math.sqrt(MAX_PIXELS / (width * height)));
  const canvas = document.createElement('canvas');
  canvas.width = Math.max(1, Math.round(width * scale));
  canvas.height = Math.max(1, Math.round(height * scale));

  const context = canvas.getContext('2d');
  if (!context) throw new Error('이미지를 변환할 수 없습니다.');
  context.fillStyle = '#fff';   // 투명한 배경이 검게 나오지 않도록 흰색으로 채운다
  context.fillRect(0, 0, canvas.width, canvas.height);
  context.imageSmoothingQuality = 'high';
  context.drawImage(bitmap, 0, 0, canvas.width, canvas.height);
  bitmap.close();

  const blob = await new Promise<Blob | null>(resolve => canvas.toBlob(resolve, 'image/jpeg', 0.92));
  if (!blob) throw new Error('이미지를 변환할 수 없습니다.');
  return { blob, width, height };
}

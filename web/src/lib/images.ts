// Campaign pictures are files of the media service. Pages load them through this site's own
// /api/v1/media/files/<id> route, which answers with a redirect to where the file is stored, so
// a page never loads a picture from an address someone typed in.

const MEDIA_FILE =
  /\/api\/v1\/media\/files\/([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}(?:\.[a-z0-9]{1,5})?)$/i;

/** The same-origin address of a campaign picture, or null when it is not a media service file. */
export function imageSource(url: string | undefined | null): string | null {
  if (!url) return null;
  let path: string;
  try {
    path = new URL(url, "http://placeholder.invalid").pathname;
  } catch {
    return null;
  }
  const match = MEDIA_FILE.exec(path);
  return match ? `/api/v1/media/files/${match[1]}` : null;
}

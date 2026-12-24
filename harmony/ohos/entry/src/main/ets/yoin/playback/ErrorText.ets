import { BusinessError } from '@kit.BasicServicesKit';

/** Code and message for logs; any URL in the text is masked (it would carry the token). */
export function describe(e: BusinessError): string {
  if (e === undefined || e === null) {
    return 'unknown error';
  }
  const text = e.code !== undefined ? `${e.code}: ${e.message}` : `${e.message}`;
  return text.replace(new RegExp('https?://\\S+', 'g'), '<url>');
}

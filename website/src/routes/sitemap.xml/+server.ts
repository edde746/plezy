import { ANDROID_INSTALL_URL, SITE_URL } from '$lib/content/downloads';

export const prerender = true;

export function GET() {
  return new Response(`<?xml version="1.0" encoding="UTF-8"?>
<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
  <url><loc>${SITE_URL}/</loc></url>
  <url><loc>${SITE_URL}/privacy/</loc></url>
  <url><loc>${ANDROID_INSTALL_URL}</loc></url>
</urlset>\n`, { headers: { 'Content-Type': 'application/xml; charset=utf-8' } });
}

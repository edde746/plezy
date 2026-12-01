import site from '../../../site.json';

export const SITE_URL = site.url.replace(/\/+$/, '');
export const ANDROID_INSTALL_URL = `${SITE_URL}/fdroid/`;
export const FDROID_REPOSITORY_URL = `${ANDROID_INSTALL_URL}repo`;

export const releaseAsset = (name: string) =>
  `https://github.com/OpenMediaClient/plezy/releases/latest/download/${name}`;

// All architectures ship the same formats.
const LINUX_FORMATS = [
  { label: '.deb (Debian/Ubuntu)', extension: 'deb' },
  { label: '.rpm (Fedora/RHEL)', extension: 'rpm' },
  { label: '.pkg.tar.zst (Arch)', extension: 'pkg.tar.zst' },
  { label: '.tar.gz (Portable)', extension: 'tar.gz' },
];

export const linuxArchitectures = [
  { slug: 'x64', label: 'x64 (Intel/AMD)' },
  { slug: 'arm64', label: 'ARM64' },
].map(({ slug, label }) => ({
  label,
  formats: LINUX_FORMATS.map((format) => ({
    label: format.label,
    url: releaseAsset(`plezy-linux-${slug}.${format.extension}`),
  })),
}));

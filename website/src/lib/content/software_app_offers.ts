import {
  AMAZON_URL,
  APP_STORE_CANONICAL_URL,
  PLAY_STORE_CANONICAL_URL,
} from './downloads';

export type SoftwareApplicationOffer = {
  '@type': 'Offer';
  url: string;
  category: string;
  price?: string;
  priceCurrency?: 'USD';
};

// The stores' prices vary by region, so their offers name none.
export const softwareApplicationOffers: SoftwareApplicationOffer[] = [
  {
    '@type': 'Offer',
    url: APP_STORE_CANONICAL_URL,
    category: 'App Store',
  },
  {
    '@type': 'Offer',
    url: PLAY_STORE_CANONICAL_URL,
    category: 'Google Play',
  },
  {
    '@type': 'Offer',
    url: AMAZON_URL,
    category: 'Amazon Appstore',
  },
  {
    '@type': 'Offer',
    url: 'https://github.com/edde746/plezy',
    price: '0',
    priceCurrency: 'USD',
    category: 'GitHub',
  },
];

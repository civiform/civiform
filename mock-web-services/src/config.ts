import path from 'path';

export const CONFIG = {
  // The Docker image listens on all interfaces at 8000. The host-native
  // daemon bin/ starts listens on loopback at the shared port.
  PORT: Number(process.env.MOCK_WEB_SERVICES_PORT || 8000),
  HOST: process.env.MOCK_WEB_SERVICES_HOST || '0.0.0.0',
  ESRI_RESOURCES_PATH: path.join(__dirname, '../../server/test/resources/esri'),
  GEOJSON_RESOURCES_PATH: path.join(
      __dirname,
      '../../server/test/resources/geojson',
  ),
};

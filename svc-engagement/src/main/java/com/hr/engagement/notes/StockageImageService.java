package com.hr.engagement.notes;

import com.hr.engagement.config.EngagementProperties;
import com.hr.engagement.web.EngagementMetierException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;

/**
 * Stockage des images de notes de service sur MinIO (bucket {@code sirh-notes}, max 5 Mo,
 * MIME {@code image/jpeg|png|webp}) avec repli propre sur disque local si MinIO est désactivé ou
 * indisponible en environnement dev/test.
 */
@Service
public class StockageImageService {

	private static final Logger log = LoggerFactory.getLogger(StockageImageService.class);
	public static final long TAILLE_MAX_OCTETS = 5L * 1024L * 1024L;
	private static final Set<String> MIME_AUTORISES = Set.of("image/jpeg", "image/png", "image/webp");
	private static final DateTimeFormatter AMZ_DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'");
	private static final DateTimeFormatter DATE_COURTE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd");

	private final EngagementProperties.Minio minio;
	private final HttpClient httpClient;

	public StockageImageService(EngagementProperties properties) {
		this.minio = properties.getMinio();
		this.httpClient = HttpClient.newBuilder()
				.connectTimeout(Duration.ofSeconds(3))
				.build();
	}

	public ImageStockee televerser(UUID societeId, UUID noteId, MultipartFile fichier) {
		if (fichier == null || fichier.isEmpty()) {
			throw EngagementMetierException.badRequest("FICHIER_VIDE", "Le fichier image est vide.");
		}
		if (fichier.getSize() > TAILLE_MAX_OCTETS) {
			throw EngagementMetierException.badRequest("FICHIER_TROP_VOLUMINEUX",
					"L'image dépasse la taille maximale de 5 Mo.");
		}
		String contentType = fichier.getContentType();
		if (contentType == null || !MIME_AUTORISES.contains(contentType.toLowerCase())) {
			throw EngagementMetierException.badRequest("FORMAT_IMAGE_INVALIDE",
					"Format d'image non autorisé. Formats acceptés : JPEG, PNG, WebP.");
		}

		byte[] octets;
		try {
			octets = fichier.getBytes();
		} catch (IOException e) {
			throw EngagementMetierException.badRequest("LECTURE_IMAGE_IMPOSSIBLE",
					"Impossible de lire le contenu de l'image.");
		}
		verifierSignatureImage(octets, contentType.toLowerCase());

		String ext = switch (contentType.toLowerCase()) {
			case "image/png" -> "png";
			case "image/webp" -> "webp";
			default -> "jpg";
		};
		String cleObjet = societeId + "/" + noteId + "." + ext;

		if (minio.isEnabled() && hasCredentials()) {
			try {
				putMinioObject(cleObjet, octets, contentType.toLowerCase());
				return new ImageStockee(cleObjet, contentType.toLowerCase());
			} catch (Exception ex) {
				log.warn("MinIO indisponible pour PUT {} ({}), repli local utilisé", cleObjet, ex.getMessage());
			}
		}

		ecrireRepliLocal(cleObjet, octets);
		return new ImageStockee(cleObjet, contentType.toLowerCase());
	}

	public byte[] telecharger(String cleObjet) {
		if (cleObjet == null || cleObjet.isBlank() || cleObjet.contains("..")) {
			throw EngagementMetierException.notFound("IMAGE_INTROUVABLE", "Image introuvable.");
		}
		if (minio.isEnabled() && hasCredentials()) {
			try {
				byte[] bytes = getMinioObject(cleObjet);
				if (bytes != null) {
					return bytes;
				}
			} catch (Exception ex) {
				log.warn("MinIO indisponible pour GET {} ({}), lecture repli local", cleObjet, ex.getMessage());
			}
		}
		return lireRepliLocal(cleObjet);
	}

	private void verifierSignatureImage(byte[] octets, String contentType) {
		if (octets.length < 12) {
			throw EngagementMetierException.badRequest("FORMAT_IMAGE_INVALIDE", "Fichier image corrompu ou trop court.");
		}
		boolean valide = switch (contentType) {
			case "image/jpeg" -> (octets[0] & 0xFF) == 0xFF && (octets[1] & 0xFF) == 0xD8;
			case "image/png" -> (octets[0] & 0xFF) == 0x89 && octets[1] == 'P' && octets[2] == 'N' && octets[3] == 'G';
			case "image/webp" -> octets[0] == 'R' && octets[1] == 'I' && octets[2] == 'F' && octets[3] == 'F'
					&& octets[8] == 'W' && octets[9] == 'E' && octets[10] == 'B' && octets[11] == 'P';
			default -> false;
		};
		if (!valide) {
			throw EngagementMetierException.badRequest("FORMAT_IMAGE_INVALIDE",
					"Le contenu du fichier ne correspond pas au type MIME déclaré.");
		}
	}

	private boolean hasCredentials() {
		return minio.getEndpoint() != null && !minio.getEndpoint().isBlank()
				&& minio.getAccessKey() != null && !minio.getAccessKey().isBlank()
				&& minio.getSecretKey() != null && !minio.getSecretKey().isBlank();
	}

	private void putMinioObject(String cleObjet, byte[] body, String contentType) throws Exception {
		String base = minio.getEndpoint().replaceAll("/+$", "");
		String path = "/" + minio.getBucket() + "/" + cleObjet;
		URI uri = URI.create(base + path);
		HttpRequest.Builder req = HttpRequest.newBuilder(uri)
				.timeout(Duration.ofSeconds(8))
				.header("Content-Type", contentType)
				.PUT(HttpRequest.BodyPublishers.ofByteArray(body));
		signerSigV4(req, "PUT", uri, body);
		HttpResponse<byte[]> resp = httpClient.send(req.build(), HttpResponse.BodyHandlers.ofByteArray());
		if (resp.statusCode() == 404) {
			creerBucketMinio(base);
			HttpRequest.Builder retry = HttpRequest.newBuilder(uri)
					.timeout(Duration.ofSeconds(8))
					.header("Content-Type", contentType)
					.PUT(HttpRequest.BodyPublishers.ofByteArray(body));
			signerSigV4(retry, "PUT", uri, body);
			resp = httpClient.send(retry.build(), HttpResponse.BodyHandlers.ofByteArray());
		}
		if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
			throw new IllegalStateException("Statut MinIO PUT inattendu: " + resp.statusCode());
		}
	}

	private void creerBucketMinio(String base) throws Exception {
		URI bucketUri = URI.create(base + "/" + minio.getBucket());
		HttpRequest.Builder req = HttpRequest.newBuilder(bucketUri)
				.timeout(Duration.ofSeconds(5))
				.PUT(HttpRequest.BodyPublishers.noBody());
		signerSigV4(req, "PUT", bucketUri, new byte[0]);
		httpClient.send(req.build(), HttpResponse.BodyHandlers.discarding());
	}

	private byte[] getMinioObject(String cleObjet) throws Exception {
		String base = minio.getEndpoint().replaceAll("/+$", "");
		URI uri = URI.create(base + "/" + minio.getBucket() + "/" + cleObjet);
		HttpRequest.Builder req = HttpRequest.newBuilder(uri)
				.timeout(Duration.ofSeconds(8))
				.GET();
		signerSigV4(req, "GET", uri, new byte[0]);
		HttpResponse<byte[]> resp = httpClient.send(req.build(), HttpResponse.BodyHandlers.ofByteArray());
		if (resp.statusCode() == 404) {
			return null;
		}
		if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
			throw new IllegalStateException("Statut MinIO GET inattendu: " + resp.statusCode());
		}
		return resp.body();
	}

	private void signerSigV4(HttpRequest.Builder builder, String method, URI uri, byte[] payload) throws Exception {
		ZonedDateTime now = ZonedDateTime.now(ZoneOffset.UTC);
		String amzDate = AMZ_DATE_FMT.format(now);
		String dateStamp = DATE_COURTE_FMT.format(now);
		String payloadHash = sha256Hex(payload);
		String host = uri.getPort() > 0 ? uri.getHost() + ":" + uri.getPort() : uri.getHost();

		String canonicalHeaders = "host:" + host + "\n"
				+ "x-amz-content-sha256:" + payloadHash + "\n"
				+ "x-amz-date:" + amzDate + "\n";
		String signedHeaders = "host;x-amz-content-sha256;x-amz-date";
		String canonicalRequest = method + "\n"
				+ uri.getRawPath() + "\n"
				+ "\n"
				+ canonicalHeaders + "\n"
				+ signedHeaders + "\n"
				+ payloadHash;

		String scope = dateStamp + "/" + minio.getRegion() + "/s3/aws4_request";
		String stringToSign = "AWS4-HMAC-SHA256\n"
				+ amzDate + "\n"
				+ scope + "\n"
				+ sha256Hex(canonicalRequest.getBytes(StandardCharsets.UTF_8));

		byte[] kDate = hmacSha256(("AWS4" + minio.getSecretKey()).getBytes(StandardCharsets.UTF_8), dateStamp);
		byte[] kRegion = hmacSha256(kDate, minio.getRegion());
		byte[] kService = hmacSha256(kRegion, "s3");
		byte[] kSigning = hmacSha256(kService, "aws4_request");
		String signature = HexFormat.of().formatHex(hmacSha256(kSigning, stringToSign));

		String auth = "AWS4-HMAC-SHA256 Credential=" + minio.getAccessKey() + "/" + scope
				+ ", SignedHeaders=" + signedHeaders
				+ ", Signature=" + signature;

		builder.header("x-amz-date", amzDate)
				.header("x-amz-content-sha256", payloadHash)
				.header("Authorization", auth);
	}

	private static String sha256Hex(byte[] data) throws Exception {
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
	}

	private static byte[] hmacSha256(byte[] key, String data) throws Exception {
		Mac mac = Mac.getInstance("HmacSHA256");
		mac.init(new SecretKeySpec(key, "HmacSHA256"));
		return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
	}

	private void ecrireRepliLocal(String cleObjet, byte[] octets) {
		try {
			Path racine = Path.of(minio.getFallbackDir()).normalize().toAbsolutePath();
			Path cible = racine.resolve(cleObjet).normalize();
			if (!cible.startsWith(racine)) {
				throw EngagementMetierException.badRequest("CHEMIN_INVALIDE", "Clé objet invalide.");
			}
			Files.createDirectories(cible.getParent());
			Files.write(cible, octets);
		} catch (IOException e) {
			throw new IllegalStateException("Impossible d'écrire l'image en stockage local", e);
		}
	}

	private byte[] lireRepliLocal(String cleObjet) {
		try {
			Path racine = Path.of(minio.getFallbackDir()).normalize().toAbsolutePath();
			Path cible = racine.resolve(cleObjet).normalize();
			if (!cible.startsWith(racine) || !Files.exists(cible)) {
				throw EngagementMetierException.notFound("IMAGE_INTROUVABLE", "Image introuvable.");
			}
			return Files.readAllBytes(cible);
		} catch (IOException e) {
			throw EngagementMetierException.notFound("IMAGE_INTROUVABLE", "Image introuvable.");
		}
	}

	public record ImageStockee(String cleObjet, String contentType) {
	}
}

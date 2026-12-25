package com.hr.presence.service;

import com.hr.presence.config.PresenceProperties;
import com.hr.presence.domain.TypeLieu;
import org.springframework.stereotype.Component;

/**
 * Distance Haversine WGS84 (R = 6_371_000 m) — source de vérité géofence (R-P10, D-P42).
 */
@Component
public class HaversineService {

	public static final double EARTH_RADIUS_METRES = 6_371_000d;

	public double distanceMetres(double lat1, double lon1, double lat2, double lon2) {
		double phi1 = Math.toRadians(lat1);
		double phi2 = Math.toRadians(lat2);
		double dPhi = Math.toRadians(lat2 - lat1);
		double dLambda = Math.toRadians(lon2 - lon1);

		double a = Math.sin(dPhi / 2) * Math.sin(dPhi / 2)
				+ Math.cos(phi1) * Math.cos(phi2) * Math.sin(dLambda / 2) * Math.sin(dLambda / 2);
		double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
		return EARTH_RADIUS_METRES * c;
	}

	public boolean withinRadius(double distanceMetres, int radiusMetres) {
		return distanceMetres <= radiusMetres;
	}

	/**
	 * Calcule la marge d'incertitude combinée (GPS utilisateur + précision d'ancrage site), strictement bornée
	 * selon le type de lieu et le mode QR (D-P42).
	 */
	public double calculerMargeIncertitude(
			double accuracyUserMetres,
			Double precisionAncrageSiteMetres,
			int rayonMetres,
			TypeLieu typeLieu,
			boolean estBorneInterieur,
			PresenceProperties.Geofence geofence) {
		if (geofence == null || !Double.isFinite(accuracyUserMetres) || accuracyUserMetres < 0) {
			return 0.0;
		}
		double ancrage = (precisionAncrageSiteMetres != null
				&& Double.isFinite(precisionAncrageSiteMetres)
				&& precisionAncrageSiteMetres > 0)
				? precisionAncrageSiteMetres
				: (typeLieu == TypeLieu.INTERIEUR ? geofence.getPrecisionAncrageDefautInterieurMetres() : 0.0);
		double sigmaComb = Math.hypot(accuracyUserMetres, ancrage) * geofence.getFacteurIncertitude();
		if (estBorneInterieur) {
			return Math.min(sigmaComb, geofence.getMargeIncertitudeBorneInterieurMaxMetres());
		}
		if (typeLieu == TypeLieu.INTERIEUR) {
			return Math.min(sigmaComb, geofence.getMargeIncertitudeInterieurMaxMetres());
		}
		double plafondExterieur = Math.min(
				Math.max(0, rayonMetres) * geofence.getRatioMargeExterieurRayon(),
				geofence.getMargeIncertitudeExterieurMaxMetres());
		return Math.min(sigmaComb, plafondExterieur);
	}

	/** Distance effective après soustraction bornée à zéro de la marge d'incertitude (D-P42). */
	public double distanceEffective(double distanceBruteMetres, double margeIncertitudeMetres) {
		if (!Double.isFinite(distanceBruteMetres)) {
			return Double.POSITIVE_INFINITY;
		}
		double margeValide = Double.isFinite(margeIncertitudeMetres) ? Math.max(0.0, margeIncertitudeMetres) : 0.0;
		return Math.max(0.0, distanceBruteMetres - margeValide);
	}

	/** Indique si la distance effective reste dans le rayon autorisé (D-P42). */
	public boolean withinEffectiveRadius(double distanceBruteMetres, double margeIncertitudeMetres, double radiusMetres) {
		return distanceEffective(distanceBruteMetres, margeIncertitudeMetres) <= radiusMetres;
	}
}

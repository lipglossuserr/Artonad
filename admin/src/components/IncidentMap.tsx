import L from "leaflet";
import { useEffect, useRef, useState } from "react";
import {
  MapContainer,
  TileLayer,
  Marker,
  Popup,
  GeoJSON,
  useMap,
} from "react-leaflet";
import type { FeatureCollection } from "geojson";
import "leaflet/dist/leaflet.css";
import { getZones } from "../api/zones";
import { getIncidents } from "../api/incidents";
import type { IncidentSummary } from "../types/incident";
import { getIncidentById } from "../api/incidents";
import type { IncidentDetail } from "../types/incident";
import IncidentDetails from "./IncidentDetails";
import { getResponders } from "../api/responders";
import type { Responder } from "../api/responders";

type Resort = {
  id: number;
  name: string;
  location: {
    lat: number;
    lng: number;
  };
  fireEquipment?: string;
};

type ZonesResponse = {
  zones: FeatureCollection;
  resorts: Resort[];
};

function fitMapToPoints(
  map: L.Map,
  points: { lat: number; lng: number }[],
  zones?: FeatureCollection
) {
  const bounds = L.latLngBounds(
    points.map((point) => L.latLng(point.lat, point.lng))
  );
  const zoneBounds = zones ? L.geoJSON(zones).getBounds() : null;

  if (zoneBounds?.isValid()) {
    bounds.extend(zoneBounds);
  }

  if (!bounds.isValid()) return;

  if (points.length === 1 && !zoneBounds?.isValid()) {
    const [point] = points;
    map.flyTo([point.lat, point.lng], Math.max(map.getZoom(), 15), {
      duration: 0.7,
    });
  } else {
    map.fitBounds(bounds, { padding: [32, 32], maxZoom: 15 });
  }
}

function FitMapMarkers({
  incidents,
  responders,
  data,
  initialDataLoaded,
}: {
  incidents: IncidentSummary[];
  responders: Responder[];
  data: ZonesResponse | null;
  initialDataLoaded: boolean;
}) {
  const map = useMap();
  const initialized = useRef(false);
  const previousIncidentIds = useRef(new Set<number>());
  const previousResponderIds = useRef(new Set<number>());

  useEffect(() => {
    if (!initialDataLoaded) return;

    const located = incidents.filter(
      (incident) =>
        Number.isFinite(incident.location?.lat) &&
        Number.isFinite(incident.location?.lng)
    );
    const locatedResponders = responders.filter(
      (responder) =>
        Number.isFinite(responder.location?.lat) &&
        Number.isFinite(responder.location?.lng)
    );
    const incidentPoints = located.map((incident) => incident.location);
    const responderPoints = locatedResponders.map(
      (responder) => responder.location
    );
    const resortPoints = (data?.resorts ?? []).map(
      (resort) => resort.location
    );
    const allPoints = [
      ...incidentPoints,
      ...responderPoints,
      ...resortPoints,
    ];

    const unseenIncidents = located.filter(
      (incident) => !previousIncidentIds.current.has(incident.id)
    );
    const unseenResponders = locatedResponders.filter(
      (responder) => !previousResponderIds.current.has(responder.id)
    );
    previousIncidentIds.current = new Set(
      located.map((incident) => incident.id)
    );
    previousResponderIds.current = new Set(
      locatedResponders.map((responder) => responder.id)
    );

    if (!initialized.current) {
      initialized.current = true;
      fitMapToPoints(map, allPoints, data?.zones);
      return;
    }

    if (unseenIncidents.length > 0) {
      const latest = unseenIncidents.reduce((newest, incident) =>
        incident.id > newest.id ? incident : newest
      );
      map.flyTo(
        [latest.location.lat, latest.location.lng],
        Math.max(map.getZoom(), 15),
        { duration: 0.7 }
      );
    } else if (unseenResponders.length > 0) {
      fitMapToPoints(map, allPoints, data?.zones);
    }
  }, [data, incidents, initialDataLoaded, map, responders]);

  return null;
}

function createIncidentIcon(
  type: "FIRE" | "DROWNING",
  severity: "LOW" | "MEDIUM" | "HIGH"
) {
  const color =
    severity === "HIGH"
      ? "#dc2626"
      : severity === "MEDIUM"
      ? "#f59e0b"
      : "#16a34a";

  const symbol = type === "FIRE" ? "🔥" : "🌊";

  return L.divIcon({
    className: "incident-marker",
    html: `
      <div style="
        background: ${color};
        width: 38px;
        height: 38px;
        border-radius: 50%;
        border: 3px solid white;
        display: flex;
        align-items: center;
        justify-content: center;
        font-size: 20px;
        box-shadow: 0 2px 8px rgba(0,0,0,0.3);
      ">
        ${symbol}
      </div>
    `,
    iconSize: [38, 38],
    iconAnchor: [19, 19],
  });
}
function IncidentMap() {
  const [data, setData] = useState<ZonesResponse | null>(null);
  const [error, setError] = useState("");
  const [incidentError, setIncidentError] = useState("");
  const [selectedIncident, setSelectedIncident] =
  useState<IncidentDetail | null>(null);
  const [incidents, setIncidents] = useState<IncidentSummary[]>([]);
  const [incidentsLoaded, setIncidentsLoaded] = useState(false);
  const [responders, setResponders] = useState<Responder[]>([]);
  const [respondersLoaded, setRespondersLoaded] = useState(false);
  const [zonesLoaded, setZonesLoaded] = useState(false);

  useEffect(() => {
  async function loadZones() {
    try {
      const result: ZonesResponse = await getZones();
      setData(result);
    } catch (error) {
      console.error("Error loading zones:", error);
      setError("Could not load zones and resorts.");
    } finally {
      setZonesLoaded(true);
    }
  }

  loadZones();
}, []);

  useEffect(() => {
  async function loadIncidents() {
    try {
      const data = await getIncidents();
      setIncidents(data);
      setIncidentError("");
    } catch (error) {
      console.error("Error loading incidents:", error);
      setIncidentError(
        "Could not load incidents. Check the admin session and API connection."
      );
    } finally {
      setIncidentsLoaded(true);
    }
  }

  loadIncidents();

  const interval = setInterval(loadIncidents, 5000);

  return () => clearInterval(interval);
}, []);
  
useEffect(() => {
  async function loadResponders() {
    try {
      const result = await getResponders();
      setResponders(result);
    } catch (error) {
      console.error("Error loading responders:", error);
    } finally {
      setRespondersLoaded(true);
    }
  }

  loadResponders();
  const interval = setInterval(loadResponders, 10000);

  return () => clearInterval(interval);
}, []);

  async function handleSelectIncident(id: number) {
  try {
    const details = await getIncidentById(id);
    setSelectedIncident(details);
  } catch (error) {
    console.error("Failed to load incident details:", error);
  }
}
  return (
    <div>
      {error && <p style={{ color: "red" }}>{error}</p>}
      {incidentError && (
        <p role="alert" style={{ color: "red" }}>
          {incidentError}
        </p>
      )}

      <MapContainer
        center={[21.420, 91.977]}
        zoom={15}
        style={{ height: "450px", width: "100%" }}
      >
        <FitMapMarkers
          incidents={incidents}
          responders={responders}
          data={data}
          initialDataLoaded={incidentsLoaded && respondersLoaded && zonesLoaded}
        />
        <TileLayer
          attribution="&copy; OpenStreetMap contributors"
          url="https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png"
        />

        {/* Temporary incident marker */}
        {incidents.map((incident) => (
         <Marker
            key={incident.id}
            position={[
            incident.location.lat,
            incident.location.lng,
        ]}
        icon={createIncidentIcon(incident.type, incident.severity)}
        eventHandlers={{
            click: () => handleSelectIncident(incident.id),
        }}
        >
        <Popup>
            <strong>
                {incident.type === "FIRE" ? "🔥 Fire" : "🌊 Drowning"}
        </strong>
        <p>Incident ID: {incident.id}</p>
        <p>Severity: {incident.severity}</p>
        <p>Status: {incident.status}</p>
    </Popup>
  </Marker>
   ))}

     

{/* Responder markers */}
{responders
  .filter(
    (responder) =>
      responder.location &&
      Number.isFinite(responder.location.lat) &&
      Number.isFinite(responder.location.lng)
  )
  .map((responder) => (
    <Marker
      key={`responder-${responder.id}`}
      position={[
        responder.location.lat,
        responder.location.lng,
      ]}
      opacity={responder.available ? 1 : 0.4}
    >
      <Popup>
        <strong>{responder.name}</strong>
        <p>Role: {responder.role}</p>
        <p>
          Availability:{" "}
          {responder.available ? "Available" : "Unavailable"}
        </p>
      </Popup>
    </Marker>
  ))}


        {/* Risk-zone polygons */}
        
{/* Risk-zone polygons */}
{data?.zones && (
  <GeoJSON
    data={data.zones}
    style={(feature) => {
      const riskLevel = feature?.properties?.riskLevel;

      return {
        color: riskLevel === "HIGH" ? "#dc2626" : "#eab308",
        fillColor: riskLevel === "HIGH" ? "#ef4444" : "#facc15",
        fillOpacity: 0.25,
        weight: 2,
      };
    }}
    onEachFeature={(feature, layer) => {
      const name = feature.properties?.name ?? "Unnamed zone";
      const riskLevel =
        feature.properties?.riskLevel ?? "Unknown";

      layer.bindPopup(
        `<strong>${name}</strong><p>Risk: ${riskLevel}</p>`
      );
    }}
  />
)}


        {/* Resort markers */}
        {data?.resorts?.map((resort) => (
          <Marker
            key={`resort-${resort.id}`}
            position={[
              resort.location.lat,
              resort.location.lng,
            ]}
          >
            <Popup>
              <strong>{resort.name}</strong>
              <p>
                Fire equipment:{" "}
                {resort.fireEquipment || "Not available"}
              </p>
            </Popup>
          </Marker>
        ))}
      </MapContainer>
       <IncidentDetails incident={selectedIncident} />
    </div>
  );
}

export default IncidentMap;

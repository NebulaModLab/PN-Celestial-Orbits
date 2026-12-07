package purplenebula.celestialorbits.renderers;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.*;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.impl.campaign.BaseCustomEntityPlugin;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.campaign.CampaignAsteroid;
import com.fs.starfarer.campaign.CampaignTerrain;
import com.fs.starfarer.campaign.RingBand;
import com.fs.starfarer.campaign.fleet.CampaignFleet;
import lunalib.lunaSettings.LunaSettings;
import org.apache.log4j.Logger;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.lwjgl.opengl.GL11;
import org.lwjgl.util.vector.Vector2f;

import java.awt.*;
import java.io.IOException;
import java.util.*;
import java.util.List;

/**
 * Version 2 of the EntityOrbitRenderer plugin<br>
 * Changes:<br>
 * - Iterates through all entities on rendering<br>
 * - Doesn't make use of a unique orbit map, instead registering already drawn orbits, and if another orbit is tried to
 * be drawn with the same orbit focus and radius, skips it.
 */
public class EntityOrbitRendererV2 extends BaseCustomEntityPlugin {
    private static final Logger log = Logger.getLogger(EntityOrbitRendererV2.class);

    private Set<String> entityBlacklist = new HashSet<>();
    private Map<SectorEntityToken,Float> uniqueOrbits = new HashMap<>();
    private Map<SectorEntityToken,Float> secondaryOrbits = new HashMap<>();
    boolean populatedOrbitCandidates = false;
    String visualsSetting = "";
    String researchSetting = "";
    String courseFocusSetting = "";

    float dRed = 0.7f;
    float dGreen = 0.8f;
    float dBlue = 1.0f;
    float dAlpha = 0.18f;

    private SectorEntityToken entity;

    @Override
    public void advance(float amount) {
        super.advance(amount);
    }

    @Override
    public void init(SectorEntityToken entity, Object pluginParams) {
        super.init(entity, pluginParams);
        this.entity = entity;
    }

    @Override
    public float getRenderRange() {
        return  10000000f;
    }

//    private Map<SectorEntityToken, Float> entityToRender = new LinkedHashMap<>();
//    private Map<SectorEntityToken, Float> renderedOrbits = new LinkedHashMap<>();
    private final List<SectorEntityToken> orbitCandidates = new ArrayList<>();

    @Override
    public void render(CampaignEngineLayers layer, ViewportAPI viewport) {

        // If given layer is not TERRAIN_2, skip rendering
        if (layer != CampaignEngineLayers.TERRAIN_2) return;

        // If mod is disabled in Settings, skip rendering
        if (Boolean.TRUE.equals(LunaSettings.getBoolean("PN_CelestialOrbits", "celorb_disableModBoolean"))) return;

        // If visual or research setting changed, clear orbits, repopulate blacklist, run duplicate filter again
        if (!visualsSetting.equals(LunaSettings.getString("PN_CelestialOrbits", "celorb_visualsRadio")) ||
                !researchSetting.equals(LunaSettings.getString("PN_CelestialOrbits", "celorb_researchRadio"))) {
//            uniqueOrbits.clear();
            orbitCandidates.clear();
            visualsSetting = LunaSettings.getString("PN_CelestialOrbits", "celorb_visualsRadio");
            researchSetting = LunaSettings.getString("PN_CelestialOrbits", "celorb_researchRadio");
            try {
                entityBlacklist = populateEntityBlacklist();
            } catch (JSONException | IOException e) {
                throw new RuntimeException(e);
            }
            populatedOrbitCandidates = false;
        }

        // V4
        if (!populatedOrbitCandidates) {
            orbitCandidates.clear();

            // Populate visuals setting variable
            visualsSetting = LunaSettings.getString("PN_CelestialOrbits", "celorb_visualsRadio");
            // Populate research setting variable
            researchSetting = LunaSettings.getString("PN_CelestialOrbits", "celorb_researchRadio");

            // Check if visualsSetting is null, if so, throw an error
            if (visualsSetting == null)
                throw new RuntimeException("Unable to find LunaSetting 'celorb_visualsRadio' for mod 'PN_CelestialOrbits'");
            // Check if researchSetting is null, if so, throw an error
            if (researchSetting == null)
                throw new RuntimeException("Unable to find LunaSetting 'celorb_researchRadio' for mod 'PN_CelestialOrbits'");

            // Starsystem from renderer entity (usually current system player is in or was in last
            StarSystemAPI starSystem = entity.getStarSystem();

            // Create alterable list of remaining entities from the star system's entire entities list
            List<SectorEntityToken> remainingEntities = new ArrayList<>(starSystem.getAllEntities());

            // Process planet entities
            for (PlanetAPI planet : starSystem.getPlanets()) {
//                if (planet.isBlackHole()) continue;
//                if (hasDuplicateRadius(planet)) continue;
                if (planet.getOrbitFocus() == null) continue;

                orbitCandidates.add(planet);
//                addUniqueOrbit(planet);
                remainingEntities.remove(planet);
            }

            // Process all remaining entities
            for (SectorEntityToken systemEntity : remainingEntities) {

                if (!isValidOrbitCandidate(systemEntity)) continue;

                orbitCandidates.add(systemEntity);
//                addUniqueOrbit(systemEntity);
            }

            populatedOrbitCandidates = true;
        }

        List<SectorEntityToken> drawnOrbits = new ArrayList<>();

        SectorEntityToken currentCourseTarget = Global.getSector().getCampaignUI().getCurrentCourseTarget();

        // Get the course focus setting
        courseFocusSetting = LunaSettings.getString("PN_CelestialOrbits", "celorb_courseFocusRadio");
        // If it's null, throw an error
        if (courseFocusSetting == null) {
            throw new RuntimeException("Unable to find LunaSetting 'celorb_courseFocusRadio' for mod 'PN_CelestialOrbits'");
        }

        // Check if a course is set, if so, prioritize drawing that orbit
        if (currentCourseTarget != null && currentCourseTarget.getOrbitFocus() != null) {
            if (isValidOrbitCandidate(currentCourseTarget))
                drawOrbitIfEligible(currentCourseTarget, drawnOrbits, viewport);
        }

        // Iterate through orbit candidates
        for (SectorEntityToken orbitEntity : orbitCandidates) {
            if (orbitEntity == currentCourseTarget) continue;
            if (isValidOrbitCandidate(orbitEntity)) {

                // In Filter mode, ignore candidates that don't share the target's orbit
                if (courseFocusSetting.equals("Filter") && currentCourseTarget != null
                        && currentCourseTarget.getOrbitFocus() != null
                        && !isSameOrbit(orbitEntity, currentCourseTarget)) {
                    continue;
                }

                drawOrbitIfEligible(orbitEntity, drawnOrbits, viewport);

                // In Filter mode, stop once the target's orbit has been drawn
                if (courseFocusSetting.equals("Filter") && currentCourseTarget != null && !drawnOrbits.isEmpty()) {
                    break;
                }
            }
        }

    }

    private boolean isSameOrbit(SectorEntityToken first, SectorEntityToken second) {
        return first.getOrbitFocus() == second.getOrbitFocus() &&
                first.getCircularOrbitRadius() == second.getCircularOrbitRadius();
    }

    private boolean isValidOrbitCandidate(SectorEntityToken entity) {
        if (entity.getOrbitFocus() == null) return false;

        if (!(entity instanceof PlanetAPI)) {
            // Skip entities that shouldn't have an orbit drawn
            if (isForbiddenEntityType(entity)) return false;

            // Skip custom entities if blacklisted
            String customEntityType = entity.getCustomEntityType();
            if (customEntityType != null && entityBlacklist != null && entityBlacklist.contains(customEntityType)) {
                return false;
            }
        }

        return true;
    }

    private void drawOrbitIfEligible(SectorEntityToken orbitEntity, List<SectorEntityToken> drawnOrbits,
                                     ViewportAPI viewport) {

        // Check whether this entity is currently eligible
        if (!shouldRenderEntityOrbit(orbitEntity)) return;

        // Check whether an equivalent orbit has already been drawn
        for (SectorEntityToken drawnEntity : drawnOrbits) {
            boolean sameFocus =
                    orbitEntity.getOrbitFocus() == drawnEntity.getOrbitFocus();

            boolean sameRadius = orbitEntity.getCircularOrbitRadius() == drawnEntity.getCircularOrbitRadius();

            if (sameFocus && sameRadius) return;
        }

        // Set default color values
        dRed = 0.7f;
        dGreen = 0.8f;
        dBlue = 1.0f;
        dAlpha = 0.18f;

        // Set orbit line colors
        // Set orbit line color alpha
        Integer colorAlphaInt = LunaSettings.getInt("PN_CelestialOrbits", "celorb_orbitColorAlpha");
        if (colorAlphaInt != null) dAlpha = (float) colorAlphaInt / 255;

        // if custom color is enabled, change color to custom
        if (Boolean.TRUE.equals(LunaSettings.getBoolean("PN_CelestialOrbits", "celorb_orbitColorCustomBoolean"))) {
            Color color = LunaSettings.getColor("PN_CelestialOrbits", "celorb_orbitColorPicker");
            if (color != null) {
                dRed = (float) color.getRed() / 255;
                dGreen = (float) color.getGreen() / 255;
                dBlue = (float) color.getBlue() / 255;
            }
            else {
                log.error("Failed to grab custom color value.");
                dRed = 0.7f;
                dGreen = 0.8f;
                dBlue = 1.0f;
            }
        }

        // if faction color is enabled, and market has faction owner that is not neutral, change color to faction primary color
        if (Boolean.TRUE.equals(LunaSettings.getBoolean("PN_CelestialOrbits", "celorb_orbitColorFactionBoolean"))) {
            MarketAPI market = orbitEntity.getMarket();
            if (market != null && market.getFaction() != null && !market.getFaction().getId().equals(Factions.NEUTRAL)) {
                Color color = market.getFaction().getColor();
                if (color != null) {
                    dRed = (float) color.getRed() / 255;
                    dGreen = (float) color.getGreen() / 255;
                    dBlue = (float) color.getBlue() / 255;
                } else {
                    log.error("Failed to grab custom color value.");
                    dRed = 0.7f;
                    dGreen = 0.8f;
                    dBlue = 1.0f;
                }
            }
        }


        // Get current course target (right-click on the map)
        SectorEntityToken currentCourseTarget = Global.getSector().getCampaignUI().getCurrentCourseTarget();
        if (currentCourseTarget != null && orbitEntity == currentCourseTarget) {

            // Populate current course focus setting variable
            courseFocusSetting = LunaSettings.getString("PN_CelestialOrbits", "celorb_courseFocusRadio");
            // Check if courseFocusSetting is null, if so, throw an error
            if (courseFocusSetting == null)
                throw new RuntimeException("Unable to find LunaSetting 'celorb_courseFocusRadio' for mod 'PN_CelestialOrbits'");

            // If "Course Focus" is set to "Highlight" or "Filter"
            if (courseFocusSetting.equals("Highlight") || courseFocusSetting.equals("Filter")) {
                Color color = new Color(241, 185, 0);
                dRed = (float) color.getRed() / 255;
                dGreen = (float) color.getGreen() / 255;
                dBlue = (float) color.getBlue() / 255;
                dAlpha = 0.18f;
            }

        }


        // Draw the orbit
        Vector2f center = orbitEntity.getOrbitFocus().getLocation();
        float radius = orbitEntity.getCircularOrbitRadius();



        drawEntityOrbit(center, radius, viewport);

        // Only now register the orbit as drawn
        drawnOrbits.add(orbitEntity);

    }

    public EntityOrbitRendererV2 getLocalInstance() {
        CampaignFleetAPI playerFleet = Global.getSector().getPlayerFleet();
        if (playerFleet == null) return null;
        StarSystemAPI starSystem = playerFleet.getStarSystem();
        if (starSystem == null) return null;
        SectorEntityToken entityOrbitVector = starSystem.getEntityById("entity_orbit_vector");
        if (entityOrbitVector == null) return null;

        return (EntityOrbitRendererV2) entityOrbitVector.getCustomPlugin();
    }

    private SectorEntityToken getSecondaryEntityOrbitIfExists(SectorEntityToken originalEntity) {
        // The circular orbit radius of the entity
        float radius = originalEntity.getCircularOrbitRadius();
        for (Map.Entry<SectorEntityToken, Float> secondaryOrbitEntity : secondaryOrbits.entrySet()) {

            if (secondaryOrbitEntity.getKey().getOrbitFocus() == originalEntity.getOrbitFocus() &&
                    secondaryOrbitEntity.getValue() == radius) {
                return secondaryOrbitEntity.getKey();
            }

        }
        return null;
    }

    private boolean shouldRenderEntityOrbit(SectorEntityToken entity) {

        // Check if orbit object is a jump point object - continue if so
        if (entity instanceof JumpPointAPI) return false;
        // Check through visuals setting if something needs to be filtered
        if (visualsSetting.equals("Only Planetary Bodies")) {
            if (!(entity instanceof PlanetAPI)) return false;
            PlanetAPI planet = (PlanetAPI) entity;
            if (planet.isBlackHole()) return false;
        } else if (visualsSetting.equals("Stations Included")) {

            // Check if orbit object has certain tag - continue if so
            List<String> excluded_tags = Arrays.asList(Tags.COMM_RELAY, Tags.GATE, Tags.NAV_BUOY,
                    Tags.SENSOR_ARRAY, Tags.WARNING_BEACON);
            if (excluded_tags.stream().anyMatch(entity::hasTag)) return false;
        }
        // Check if orbit object is a station - continue or show dependent on statement and setting
        if (entity.hasTag(Tags.STATION) && entity.getMarket() != null &&
                !LunaSettings.getString("PN_CelestialOrbits", "celorb_researchRadio").equals("Always show")) {
            // Check if station has been visited before or not | If so, draw orbit, else don't
            if (!entity.getMarket().getMemory().getBoolean("$isSurveyed")) return false;
            if (!entity.getMarket().getMemory().getBoolean("$visitedBefore")) return false;
        }

        // Run Orbit Research setting checks
        if (entity instanceof PlanetAPI) {
            PlanetAPI planet = (PlanetAPI) entity;
            // If research setting is set to "On Full Survey"
            switch (researchSetting) {
                case "On Full Survey" -> {
                    // // Skip showing the orbit if it isn't fully surveyed
                    if (entity.getMarket() != null && planet.getMarket().getSurveyLevel() != MarketAPI.SurveyLevel.FULL) return false;
                }
                // If research setting is set to "Preliminary"
                case "Preliminary" -> {
                    // Skip showing the orbit if it isn't fully or preliminary surveyed
                    if (entity.getMarket() != null && planet.getMarket().getSurveyLevel() != MarketAPI.SurveyLevel.FULL &&
                            planet.getMarket().getSurveyLevel() != MarketAPI.SurveyLevel.PRELIMINARY) return false;
                }
                // If research setting is set to "Passively"
                case "Passively" -> {
                    // Skip if planet memory has $celorb_PassivelyDiscovered unset or set to false
                    if (!planet.getMemoryWithoutUpdate().getBoolean("$celorb_PassivelyDiscovered")) return false;
                }
                // If research setting is set to "Orbital"
                case "Orbital" -> {
                    // Skip if planet memory has $celorb_isMeasured unset or set to false
                    if (!planet.getMemoryWithoutUpdate().getBoolean("$celorb_isMeasured")) return false;
                }
            }
        }

        return true;
    }

    /**
     * Helper method, adds the entity to the unique orbit mapping
     * @param systemEntity The entity to possibly add to the unique orbit mapping
     */
    private void addUniqueOrbit(SectorEntityToken systemEntity) {
        // The circular orbit radius of the entity
        float radius = systemEntity.getCircularOrbitRadius();
        // Iterate through the unique orbits to see if the orbit is already present with the same orbit focus
        for (Map.Entry<SectorEntityToken, Float> uniqueOrbit : uniqueOrbits.entrySet()) {
            if (uniqueOrbit.getKey().getOrbitFocus() == systemEntity.getOrbitFocus() &&
                    uniqueOrbit.getValue() == radius) {
                // Add entity with duplicate focus and radius to secondary orbits list
                secondaryOrbits.put(systemEntity,radius);
                return;
            }
        }
        // If actual unique orbit, add to the mapping
        uniqueOrbits.put(systemEntity, radius);
    }

    private boolean hasDuplicateRadius(SectorEntityToken entity) {
        boolean skipEntry = false;
        for (Map.Entry<SectorEntityToken, Float> renderedOrbitMapEntry : uniqueOrbits.entrySet()) {
            if (renderedOrbitMapEntry.getKey().getOrbitFocus() == entity.getOrbitFocus()) {
                if (renderedOrbitMapEntry.getValue() == entity.getCircularOrbitRadius()) {
                    skipEntry = true;
                    break;
                }
            }
        }
        return skipEntry;
    }

    /**
     * Draws the entity orbit
     * @param center The center coords of the entity's orbital center
     * @param radius The radius that the entity's orbit needs to be drawn in
     */
    private void drawEntityOrbit(Vector2f center, float radius, ViewportAPI viewport) {

        // The thickness of the orbit lines
        float thickness = Math.max(1.5f, viewport.getViewMult() * 2f); // Zoom-scaled thickness
        // Amount of segments the orbits need to be drawn in
        int segments = 192; // 128–256

        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);

        GL11.glDisable(GL11.GL_TEXTURE_2D);

        // Set color of the entity's orbit
        GL11.glColor4f(dRed, dGreen, dBlue, dAlpha);

        // Begin drawing sequence
        GL11.glBegin(GL11.GL_TRIANGLE_STRIP);

        for (int i = 0; i <= segments; i++) {

            // Mathematics
            double angle = Math.PI * 2 * i / segments;
            float cos = (float)Math.cos(angle);
            float sin = (float)Math.sin(angle);

            // Outer edge
            GL11.glVertex2f(
                    center.x + cos * (radius + thickness),
                    center.y + sin * (radius + thickness)
            );

            // Inner edge
            GL11.glVertex2f(
                    center.x + cos * (radius - thickness),
                    center.y + sin * (radius - thickness)
            );
        }
        // End drawing sequence
        GL11.glEnd();
    }

    /**
     * Checks if the given entity is of a forbidden entity type
     * @param entity Entity to be checked
     * @return True if entity is listed as forbidden from being drawn
     */
    public boolean isForbiddenEntityType(SectorEntityToken entity) {

        if (entity.getOrbitFocus() == null) return true;
        if (entity.isStar()) return true;
        if (entity.isSystemCenter()) return true;
        if (entity.isPlayerFleet()) return true;
        if (entity instanceof CampaignFleet) return true;
        if (entity instanceof CampaignTerrain) return true;
        if (entity instanceof RingBand) return true;
        if (entity instanceof CampaignAsteroid) return true;
        if (entity.hasTag(Tags.ORBITAL_JUNK)) return true;
        if (entity.hasTag(Tags.STELLAR_SHADE)) return true;
        if (entity.hasTag(Tags.STELLAR_MIRROR)) return true;

        return false;
    }

    /**
     * Populates the blacklist with entity types
     * @return Entire String Set containing the blacklisted entities
     */
    public Set<String> populateEntityBlacklist() throws JSONException, IOException {
        Set<String> entityBlacklist = new HashSet<>();

        JSONArray mergedArray = Global.getSettings().getMergedSpreadsheetData("customEntityTypeId","data/config/orbit_entity_blacklist.csv");
        for (int i = 0; i < mergedArray.length(); i++) {
            JSONObject entry = mergedArray.getJSONObject(i);
            String customEntityTypeId = entry.getString("customEntityTypeId");
            boolean showWithAllCelestialObjects = entry.getBoolean("showWithAllCelestialObjects");

            // If show all celestial objects, skip showWIthAllCelestialObjects entries from being blacklisted
            if (visualsSetting.equals("All Celestial Objects")) {
                if (showWithAllCelestialObjects) continue;
                entityBlacklist.add(customEntityTypeId);
            }
            // If not all celestial objects, blacklist everything.
            else {
                entityBlacklist.add(customEntityTypeId);
            }

        }

        return entityBlacklist;
    }
}

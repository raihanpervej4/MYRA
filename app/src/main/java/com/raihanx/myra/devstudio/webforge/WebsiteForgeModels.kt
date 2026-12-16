package com.raihanx.myra.devstudio.webforge

/**
 * Core domain models for MYRA Website Forge.
 * Created by Raihan Sir.
 */
enum class WebsiteCategory(val displayName: String, val subTypes: String) {
    BUSINESS("Business Websites", "Company, Startup, Agency, Corporate, Digital Marketing"),
    ECOMMERCE("E-commerce Websites", "Shopping, Catalog, Fashion, Electronics, Cart & Product Pages"),
    PERSONAL("Personal Websites", "Portfolio, Resume, Creator, YouTube Channel, Personal Brand"),
    GAMING("Gaming Websites", "Gaming Community, Esports, Portfolio, Game Landing, Gaming News"),
    CREATIVE("Creative Websites", "Photography, Animation, Art Portfolio, Music, Video Studio"),
    EDUCATIONAL("Educational Websites", "School, Online Learning, Courses, Educational Blog"),
    ADVANCED("Advanced Web Apps", "SaaS Dashboard, AI Tool, Admin Panel, 3D Interactive, Landing Page"),
    CUSTOM("Custom Idea", "Any custom website concept described by voice or text")
}

enum class WebsiteDesignStyle(val displayName: String, val cssTokenHint: String) {
    PREMIUM_MINIMALIST("Premium Minimalist", "Generous whitespace, crisp hairline borders, monochrome + subtle accent typography"),
    APPLE_INSPIRED("Apple-inspired Design", "Editorial bold display headings, smooth parallax sections, clean light/dark contrast cards"),
    LIQUID_GLASS("Liquid Glass", "Translucent frosted blur layers, soft rose/magenta luminous highlights, fluid pill cards"),
    GLASSMORPHISM("Glassmorphism", "Frosted rgba surfaces with backdrop-filter: blur(18px) and glowing gradients"),
    FUTURISTIC_UI("Futuristic UI", "HUD corner reticles, crisp cyan/magenta telemetry accents, dark aerospace grid"),
    CYBERPUNK("Cyberpunk", "High-contrast neon pink/cyan edge glow, dark synth backdrop, glitch hover states"),
    MODERN_BUSINESS("Modern Business", "Trust badges, clean KPI metrics row, structured conversion CTAs"),
    LUXURY_DESIGN("Luxury Design", "Deep obsidian charcoal with warm champagne gold accents and editorial serif headings"),
    THREE_D_INTERACTIVE("3D Interactive Design", "Full-bleed Three.js animated WebGL geometry responding to touch and pointer movement"),
    PROFESSIONAL_DARK("Professional Dark Mode", "Slate #090D16 surface hierarchy with soft indigo elevation"),
    MODERN_LIGHT("Modern Light Mode", "Clean porcelain #F8FAFC surface with crisp slate typography and soft shadows")
}

data class WebsiteVersionSnapshot(
    val versionId: String,
    val timestamp: Long,
    val note: String,
    val fileCount: Int,
    val directoryPath: String
)

data class WebsiteAuditIssue(
    val severity: String, // "HIGH", "MEDIUM", "INFO"
    val filePath: String,
    val message: String,
    val recommendation: String
)

data class WebsiteDeploymentRecord(
    val projectId: String,
    val projectName: String,
    val provider: String, // "GitHub Pages", "Netlify", "Vercel"
    val deployedUrl: String,
    val deployedAt: Long
)

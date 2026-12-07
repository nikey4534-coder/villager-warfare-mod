package com.villagerwarfare.entity.projectile;

import com.villagerwarfare.registry.ModDamageTypes;
import java.util.Map;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.damagesource.DamageType;

public record ShellStats(
        String id,
        float damage,
        double speedOrRange,
        double gravity,
        double drag,
        float spreadDegrees,
        int pierceCount,
        float pierceDamageFalloff,
        float explosionRadius,
        float knockbackStrength,
        int maxAgeTicks,
        int tracerColorRgb,
        float tracerWidth,
        ResourceKey<DamageType> damageType
) {
    /**
     * [塔] 四联装机枪塔：高射速、低散射、绕过无敌帧、轻微压制冲量。
     */
    public static final ShellStats QUAD_MG_ROUND = new ShellStats(
            "quad_mg_round",
            1.5F,
            56.0D,
            0.0D,
            1.0D,
            1.6F,
            0,
            1.0F,
            0.0F,
            0.05F,
            20,
            0xFFD966,
            0.045F,
            ModDamageTypes.RAPID_BALLISTIC
    );

    /**
     * [枪] 霰弹兵单发弹丸（每次齐射 7 颗）：近中距离扇形爆发，青白曳光。
     */
    public static final ShellStats SHOTGUN_PELLET = new ShellStats(
            "shotgun_pellet",
            3.2F,
            26.0D,
            0.0D,
            1.0D,
            6.8F,
            0,
            1.0F,
            0.0F,
            0.12F,
            15,
            0x7CEEFF,
            0.032F,
            ModDamageTypes.RAPID_BALLISTIC
    );

    /**
     * [盾] 防爆盾兵副武器战术手枪：稳定中近距离点射与补刀。
     */
    public static final ShellStats TACTICAL_PISTOL_ROUND = new ShellStats(
            "tactical_pistol_round",
            3.5F,
            26.0D,
            0.0D,
            1.0D,
            2.0F,
            0,
            1.0F,
            0.0F,
            0.06F,
            15,
            0xFFE680,
            0.028F,
            ModDamageTypes.RAPID_BALLISTIC
    );

    /**
     * 步枪类武器默认腰射扩散角（°）：在 0.45 高斯角偏移下，5 格内腰射有效、5 格以外明显发散以强化开镜收益。
     */
    public static final float RIFLE_HIP_SPREAD_DEGREES = 14.0F;

    /**
     * [步枪] 玩家制式突击步枪（腰射）：500 RPM、单发 1.5、射程 150 格、高腰射扩散（14.0°，5 格内有效）。
     */
    public static final ShellStats ASSAULT_RIFLE_HIP = new ShellStats(
            "assault_rifle_hip",
            1.5F,
            150.0D,
            0.0D,
            1.0D,
            RIFLE_HIP_SPREAD_DEGREES,
            0,
            1.0F,
            0.0F,
            0.04F,
            18,
            0xFFE8A3,
            0.028F,
            ModDamageTypes.RAPID_BALLISTIC
    );

    /**
     * [步枪] 玩家制式突击步枪（右键开镜精确瞄准）：射程 150 格，散布收束至 0.7°。
     */
    public static final ShellStats ASSAULT_RIFLE_ADS = new ShellStats(
            "assault_rifle_ads",
            1.5F,
            150.0D,
            0.0D,
            1.0D,
            0.7F,
            0,
            1.0F,
            0.0F,
            0.04F,
            18,
            0xFFE8A3,
            0.028F,
            ModDamageTypes.RAPID_BALLISTIC
    );

    /**
     * [枪] 制式突击步枪（AI 步兵预留参数）：射程 38 格、散布 1.8°。
     */
    public static final ShellStats ASSAULT_RIFLE_ROUND = new ShellStats(
            "assault_rifle_round",
            1.5F,
            38.0D,
            0.0D,
            1.0D,
            1.8F,
            0,
            1.0F,
            0.0F,
            0.04F,
            18,
            0xFFE8A3,
            0.028F,
            ModDamageTypes.RAPID_BALLISTIC
    );

    /**
     * [塔] 重型炮塔高爆炮弹（30 发/分钟）：高初速低伸弹道，3.5 格范围高爆。
     */
    public static final ShellStats CANNON_TURRET_SHELL = new ShellStats(
            "cannon_turret_shell",
            16.0F,
            2.85D,
            0.022D,
            0.996D,
            0.45F,
            0,
            1.0F,
            3.5F,
            0.55F,
            140,
            0xFF8C2A,
            0.11F,
            ModDamageTypes.HIGH_EXPLOSIVE_SHELL
    );

    /**
     * 通用轻型抛物线高爆弹（供 BaseShellEntity 与后续步战车/炮兵扩展）。
     */
    public static final ShellStats LIGHT_HE_SHELL = new ShellStats(
            "light_he_shell",
            10.0F,
            2.4D,
            0.025D,
            0.995D,
            0.6F,
            0,
            1.0F,
            2.5F,
            0.65F,
            160,
            0xFF9F43,
            0.09F,
            ModDamageTypes.HIGH_EXPLOSIVE_SHELL
    );

    /**
     * [重] 重装铁傀儡右臂六管旋转加特林（1000 RPM，带过热冷却）：高射速压制火网、炽黄曳光。
     */
    public static final ShellStats HEAVY_MECH_GATLING_ROUND = new ShellStats(
            "heavy_mech_gatling_round",
            1.6F,
            46.0D,
            0.0D,
            1.0D,
            2.4F,
            0,
            1.0F,
            0.0F,
            0.05F,
            20,
            0xFFCC44,
            0.036F,
            ModDamageTypes.RAPID_BALLISTIC
    );

    /**
     * [重] 重装铁傀儡肩载制导导弹：两段式弹出制导，直击 11.0 伤害 + 3.0 格爆破。
     */
    public static final ShellStats HEAVY_MECH_MISSILE = new ShellStats(
            "heavy_mech_missile",
            11.0F,
            1.35D,
            0.0D,
            1.0D,
            0.0F,
            0,
            1.0F,
            3.0F,
            0.55F,
            120,
            0xFF6E2A,
            0.10F,
            ModDamageTypes.GUIDED_MISSILE
    );

    /**
     * [重] 重装铁傀儡臂载重型霰弹炮单发弹丸（每次齐射 9 颗）：近中距高密扇面清杂。
     */
    public static final ShellStats MECH_HEAVY_SHOTGUN_PELLET = new ShellStats(
            "mech_heavy_shotgun_pellet",
            3.2F,
            24.0D,
            0.0D,
            1.0D,
            7.4F,
            0,
            1.0F,
            0.0F,
            0.16F,
            16,
            0x7CEEFF,
            0.036F,
            ModDamageTypes.RAPID_BALLISTIC
    );

    /**
     * [重] 重装铁傀儡臂载精确连发步枪（3 发点射 · 无过热）：高精度中距点杀轻甲与步兵。
     */
    public static final ShellStats MECH_BURST_RIFLE_ROUND = new ShellStats(
            "mech_burst_rifle_round",
            3.4F,
            46.0D,
            0.0D,
            1.0D,
            1.15F,
            0,
            1.0F,
            0.0F,
            0.08F,
            20,
            0x72FFB8,
            0.034F,
            ModDamageTypes.RAPID_BALLISTIC
    );

    /**
     * [重] 重装铁傀儡肩载重型榴弹炮：抛物线大范围高爆重弹（4.2 格 AoE + 强击飞压制）。
     */
    public static final ShellStats MECH_SHOULDER_HOWITZER_SHELL = new ShellStats(
            "mech_shoulder_howitzer_shell",
            18.0F,
            2.35D,
            0.032D,
            0.994D,
            0.75F,
            0,
            1.0F,
            4.2F,
            0.95F,
            160,
            0xFF7B24,
            0.12F,
            ModDamageTypes.HIGH_EXPLOSIVE_SHELL
    );

    /**
     * [重] 重装铁傀儡肩载反器材穿甲炮：28.0 高穿透直击，破盾穿甲（#bypasses_shield）点杀重型单位。
     */
    public static final ShellStats MECH_ANTI_MATERIEL_ROUND = new ShellStats(
            "mech_anti_materiel_round",
            28.0F,
            62.0D,
            0.0D,
            1.0D,
            0.35F,
            2,
            0.78F,
            0.0F,
            0.45F,
            25,
            0x66EEFF,
            0.095F,
            ModDamageTypes.ARMOR_PIERCING
    );

    private static final Map<String, ShellStats> REGISTRY = Map.ofEntries(
            Map.entry(QUAD_MG_ROUND.id(), QUAD_MG_ROUND),
            Map.entry(SHOTGUN_PELLET.id(), SHOTGUN_PELLET),
            Map.entry(TACTICAL_PISTOL_ROUND.id(), TACTICAL_PISTOL_ROUND),
            Map.entry(ASSAULT_RIFLE_HIP.id(), ASSAULT_RIFLE_HIP),
            Map.entry(ASSAULT_RIFLE_ADS.id(), ASSAULT_RIFLE_ADS),
            Map.entry(ASSAULT_RIFLE_ROUND.id(), ASSAULT_RIFLE_ROUND),
            Map.entry(CANNON_TURRET_SHELL.id(), CANNON_TURRET_SHELL),
            Map.entry(LIGHT_HE_SHELL.id(), LIGHT_HE_SHELL),
            Map.entry(HEAVY_MECH_GATLING_ROUND.id(), HEAVY_MECH_GATLING_ROUND),
            Map.entry(HEAVY_MECH_MISSILE.id(), HEAVY_MECH_MISSILE),
            Map.entry(MECH_HEAVY_SHOTGUN_PELLET.id(), MECH_HEAVY_SHOTGUN_PELLET),
            Map.entry(MECH_BURST_RIFLE_ROUND.id(), MECH_BURST_RIFLE_ROUND),
            Map.entry(MECH_SHOULDER_HOWITZER_SHELL.id(), MECH_SHOULDER_HOWITZER_SHELL),
            Map.entry(MECH_ANTI_MATERIEL_ROUND.id(), MECH_ANTI_MATERIEL_ROUND)
    );

    public static ShellStats byId(String id) {
        return REGISTRY.getOrDefault(id, LIGHT_HE_SHELL);
    }

    public ShellStats withSpreadMultiplier(float multiplier) {
        if (Math.abs(multiplier - 1.0F) < 1.0E-4F) {
            return this;
        }
        return new ShellStats(
                this.id,
                this.damage,
                this.speedOrRange,
                this.gravity,
                this.drag,
                this.spreadDegrees * multiplier,
                this.pierceCount,
                this.pierceDamageFalloff,
                this.explosionRadius,
                this.knockbackStrength,
                this.maxAgeTicks,
                this.tracerColorRgb,
                this.tracerWidth,
                this.damageType
        );
    }
}

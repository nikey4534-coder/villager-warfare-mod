package com.villagerwarfare.entity.projectile;

import com.villagerwarfare.combat.UnitTag;
import com.villagerwarfare.combat.WeaponDamageProfile;
import com.villagerwarfare.combat.WeaponDamageProfile.WeaponTrait;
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
        ResourceKey<DamageType> damageType,
        WeaponDamageProfile damageProfile
) {
    public ShellStats(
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
        this(
                id,
                damage,
                speedOrRange,
                gravity,
                drag,
                spreadDegrees,
                pierceCount,
                pierceDamageFalloff,
                explosionRadius,
                knockbackStrength,
                maxAgeTicks,
                tracerColorRgb,
                tracerWidth,
                damageType,
                WeaponDamageProfile.NEUTRAL
        );
    }

    /**
     * [塔] 四联装机枪塔：高射速、低散射、对轻甲/空中克制，无反重甲/反建筑特性（对建筑仅 10% 伤害）。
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
            ModDamageTypes.RAPID_BALLISTIC,
            WeaponDamageProfile.builder()
                    .ranged()
                    .trait(WeaponTrait.ANTI_LIGHT)
                    .trait(WeaponTrait.ANTI_AIR)
                    .bonus(UnitTag.LIGHT, 1.25F)
                    .bonus(UnitTag.AIR, 1.35F)
                    .build()
    );

    /**
     * [枪] 霰弹兵单发弹丸（每次齐射 7 颗）：近中距离扇形爆发，对轻甲 ×1.35，对建筑 10%。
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
            ModDamageTypes.RAPID_BALLISTIC,
            WeaponDamageProfile.builder()
                    .ranged()
                    .trait(WeaponTrait.ANTI_LIGHT)
                    .bonus(UnitTag.LIGHT, 1.35F)
                    .build()
    );

    /**
     * [盾] 防爆盾兵副武器战术手枪：稳定中近距离点射与补刀，对轻甲 ×1.15，对建筑 10%。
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
            ModDamageTypes.RAPID_BALLISTIC,
            WeaponDamageProfile.builder()
                    .ranged()
                    .trait(WeaponTrait.ANTI_LIGHT)
                    .bonus(UnitTag.LIGHT, 1.15F)
                    .build()
    );

    /**
     * 步枪类武器默认腰射扩散角（°）：在 0.45 高斯角偏移下，5 格内腰射有效、5 格以外明显发散以强化开镜收益。
     */
    public static final float RIFLE_HIP_SPREAD_DEGREES = 14.0F;

    private static final WeaponDamageProfile ASSAULT_RIFLE_PROFILE = WeaponDamageProfile.builder()
            .ranged()
            .trait(WeaponTrait.ANTI_LIGHT)
            .bonus(UnitTag.LIGHT, 1.25F)
            .build();

    /**
     * [步枪] 玩家制式突击步枪（腰射）：500 RPM、单发 3.75、射程 150 格、高腰射扩散（14.0°）。
     */
    public static final ShellStats ASSAULT_RIFLE_HIP = new ShellStats(
            "assault_rifle_hip",
            3.75F,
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
            ModDamageTypes.RAPID_BALLISTIC,
            ASSAULT_RIFLE_PROFILE
    );

    /**
     * [步枪] 玩家制式突击步枪（右键开镜精确瞄准）：射程 150 格，散布收束至 0.7°。
     */
    public static final ShellStats ASSAULT_RIFLE_ADS = new ShellStats(
            "assault_rifle_ads",
            3.75F,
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
            ModDamageTypes.RAPID_BALLISTIC,
            ASSAULT_RIFLE_PROFILE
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
            ModDamageTypes.RAPID_BALLISTIC,
            ASSAULT_RIFLE_PROFILE
    );

    /**
     * [塔] 重型炮塔高爆炮弹（30 发/分钟 · 5.0 格高爆）：反重甲/反建筑特化（对建筑 ×1.50、对重甲 ×1.40）。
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
            5.0F,
            0.55F,
            140,
            0xFF8C2A,
            0.11F,
            ModDamageTypes.HIGH_EXPLOSIVE_SHELL,
            WeaponDamageProfile.builder()
                    .ranged()
                    .trait(WeaponTrait.ANTI_ARMORED)
                    .trait(WeaponTrait.ANTI_STRUCTURE)
                    .bonus(UnitTag.STRUCTURE, 1.50F)
                    .bonus(UnitTag.ARMORED, 1.40F)
                    .build()
    );

    /**
     * 通用轻型抛物线高爆弹（反重甲/反建筑特化：对建筑 ×1.35、对重甲 ×1.25）。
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
            ModDamageTypes.HIGH_EXPLOSIVE_SHELL,
            WeaponDamageProfile.builder()
                    .ranged()
                    .trait(WeaponTrait.ANTI_ARMORED)
                    .trait(WeaponTrait.ANTI_STRUCTURE)
                    .bonus(UnitTag.STRUCTURE, 1.35F)
                    .bonus(UnitTag.ARMORED, 1.25F)
                    .build()
    );

    /**
     * [重] 重装铁傀儡臂载六管旋转加特林（1000 RPM）：对轻甲 ×1.30、对空中 ×1.25，对建筑 10%。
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
            ModDamageTypes.RAPID_BALLISTIC,
            WeaponDamageProfile.builder()
                    .ranged()
                    .trait(WeaponTrait.ANTI_LIGHT)
                    .trait(WeaponTrait.ANTI_AIR)
                    .bonus(UnitTag.LIGHT, 1.30F)
                    .bonus(UnitTag.AIR, 1.25F)
                    .build()
    );

    /**
     * [重] 重装铁傀儡肩载制导导弹：两段式弹出制导，对巨型 ×1.50、重甲 ×1.45、建筑 ×1.45、空中 ×1.25。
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
            ModDamageTypes.GUIDED_MISSILE,
            WeaponDamageProfile.builder()
                    .ranged()
                    .trait(WeaponTrait.ANTI_ARMORED)
                    .trait(WeaponTrait.ANTI_STRUCTURE)
                    .trait(WeaponTrait.ANTI_AIR)
                    .bonus(UnitTag.MASSIVE, 1.50F)
                    .bonus(UnitTag.ARMORED, 1.45F)
                    .bonus(UnitTag.STRUCTURE, 1.45F)
                    .bonus(UnitTag.AIR, 1.25F)
                    .build()
    );

    /**
     * [重] 重装铁傀儡臂载重型霰弹炮单发弹丸（每次齐射 9 颗）：对轻甲 ×1.35，对建筑 10%。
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
            ModDamageTypes.RAPID_BALLISTIC,
            WeaponDamageProfile.builder()
                    .ranged()
                    .trait(WeaponTrait.ANTI_LIGHT)
                    .bonus(UnitTag.LIGHT, 1.35F)
                    .build()
    );

    /**
     * [重] 重装铁傀儡臂载精确连发步枪（3 发点射 · 无过热）：对轻甲 ×1.25、对空中 ×1.30，对建筑 10%。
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
            ModDamageTypes.RAPID_BALLISTIC,
            WeaponDamageProfile.builder()
                    .ranged()
                    .trait(WeaponTrait.ANTI_LIGHT)
                    .trait(WeaponTrait.ANTI_AIR)
                    .bonus(UnitTag.LIGHT, 1.25F)
                    .bonus(UnitTag.AIR, 1.30F)
                    .build()
    );

    /**
     * [重] 重装铁傀儡肩载重型榴弹炮：抛物线攻城重弹（对建筑 ×1.55、对重甲 ×1.35）。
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
            ModDamageTypes.HIGH_EXPLOSIVE_SHELL,
            WeaponDamageProfile.builder()
                    .ranged()
                    .trait(WeaponTrait.ANTI_ARMORED)
                    .trait(WeaponTrait.ANTI_STRUCTURE)
                    .bonus(UnitTag.STRUCTURE, 1.55F)
                    .bonus(UnitTag.ARMORED, 1.35F)
                    .build()
    );

    /**
     * [重] 重装铁傀儡肩载反器材穿甲炮：28.0 高穿透直击（对巨型 ×1.55、重甲 ×1.45、盾卫 ×1.35，持 ANTI_ARMORED 免受建筑衰减）。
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
            ModDamageTypes.ARMOR_PIERCING,
            WeaponDamageProfile.builder()
                    .ranged()
                    .trait(WeaponTrait.ANTI_ARMORED)
                    .trait(WeaponTrait.ANTI_SHIELDED)
                    .bonus(UnitTag.MASSIVE, 1.55F)
                    .bonus(UnitTag.ARMORED, 1.45F)
                    .bonus(UnitTag.SHIELDED, 1.35F)
                    .build()
    );

    /**
     * [重] 堡垒机甲背部架设 · 超重型磁轨炮：蓄力贯穿高能射束（62 基础穿甲，最多贯穿 5 目标，特攻巨型/重甲/建筑/盾卫）。
     */
    public static final ShellStats BASTION_RAILGUN_BEAM = new ShellStats(
            "bastion_railgun_beam",
            62.0F,
            78.0D,
            0.0D,
            1.0D,
            0.05F,
            5,
            0.84F,
            0.0F,
            0.85F,
            20,
            0x48F5FF,
            0.22F,
            ModDamageTypes.ARMOR_PIERCING,
            WeaponDamageProfile.builder()
                    .ranged()
                    .trait(WeaponTrait.ANTI_ARMORED)
                    .trait(WeaponTrait.ANTI_STRUCTURE)
                    .trait(WeaponTrait.ANTI_SHIELDED)
                    .bonus(UnitTag.MASSIVE, 1.55F)
                    .bonus(UnitTag.ARMORED, 1.50F)
                    .bonus(UnitTag.STRUCTURE, 1.50F)
                    .bonus(UnitTag.SHIELDED, 1.40F)
                    .build()
    );

    /**
     * [重] 堡垒机甲背部架设 · 攻城巨炮：大口径抛物线重型高爆弹（46 基础 + 7.5 格巨幅爆破，强效拆建筑与轰击重甲）。
     */
    public static final ShellStats BASTION_SIEGE_SHELL = new ShellStats(
            "bastion_siege_shell",
            46.0F,
            2.55D,
            0.036D,
            0.995D,
            0.65F,
            0,
            1.0F,
            7.5F,
            1.35F,
            200,
            0xFF5A1F,
            0.22F,
            ModDamageTypes.HIGH_EXPLOSIVE_SHELL,
            WeaponDamageProfile.builder()
                    .ranged()
                    .trait(WeaponTrait.ANTI_ARMORED)
                    .trait(WeaponTrait.ANTI_STRUCTURE)
                    .bonus(UnitTag.STRUCTURE, 1.70F)
                    .bonus(UnitTag.ARMORED, 1.40F)
                    .bonus(UnitTag.MASSIVE, 1.30F)
                    .build()
    );

    /**
     * [重] 堡垒机甲背部架设 · 饱和火箭炮：12 联装覆盖式火箭弹幕（11.5 直击 + 3.4 格溅射，大面积压制步兵集群）。
     */
    public static final ShellStats BASTION_SATURATION_ROCKET = new ShellStats(
            "bastion_saturation_rocket",
            11.5F,
            2.15D,
            0.030D,
            0.994D,
            3.8F,
            0,
            1.0F,
            3.4F,
            0.60F,
            180,
            0xFF942E,
            0.11F,
            ModDamageTypes.HIGH_EXPLOSIVE_SHELL,
            WeaponDamageProfile.builder()
                    .ranged()
                    .trait(WeaponTrait.ANTI_LIGHT)
                    .bonus(UnitTag.LIGHT, 1.40F)
                    .bonus(UnitTag.INFANTRY, 1.35F)
                    .bonus(UnitTag.BIOLOGICAL, 1.25F)
                    .build()
    );

    /**
     * [重] 堡垒机甲背部架设 · 信标制导炮：先激光锁定标记区域再天降重型攻城弹打击（68 伤 + 6.8 格高爆）。
     */
    public static final ShellStats BASTION_BEACON_STRIKE = new ShellStats(
            "bastion_beacon_strike",
            68.0F,
            3.5D,
            0.0D,
            1.0D,
            0.0F,
            0,
            1.0F,
            6.8F,
            1.50F,
            60,
            0xFF3B24,
            0.26F,
            ModDamageTypes.HIGH_EXPLOSIVE_SHELL,
            WeaponDamageProfile.builder()
                    .ranged()
                    .trait(WeaponTrait.ANTI_ARMORED)
                    .trait(WeaponTrait.ANTI_STRUCTURE)
                    .trait(WeaponTrait.ANTI_SHIELDED)
                    .bonus(UnitTag.STRUCTURE, 1.80F)
                    .bonus(UnitTag.ARMORED, 1.50F)
                    .bonus(UnitTag.MASSIVE, 1.45F)
                    .build()
    );

    /**
     * [载] 主战坦克机动形态 · 双联装主炮高爆穿甲弹：中距离交替直击与压制（20 直击，对重甲/建筑 ×1.35）。
     */
    public static final ShellStats MBT_TWIN_CANNON_SHELL = new ShellStats(
            "mbt_twin_cannon_shell",
            20.0F,
            3.10D,
            0.018D,
            0.996D,
            0.55F,
            0,
            1.0F,
            3.2F,
            0.65F,
            140,
            0xFFA233,
            0.105F,
            ModDamageTypes.HIGH_EXPLOSIVE_SHELL,
            WeaponDamageProfile.builder()
                    .ranged()
                    .trait(WeaponTrait.ANTI_ARMORED)
                    .trait(WeaponTrait.ANTI_STRUCTURE)
                    .bonus(UnitTag.ARMORED, 1.35F)
                    .bonus(UnitTag.STRUCTURE, 1.35F)
                    .build()
    );

    /**
     * [载] 主战坦克架设形态 · 180mm 重型脉冲攻城炮：超远距高抛震荡重弹（64 伤 + 7.8 格大范围爆破，特攻建筑/重甲/巨型/盾卫）。
     */
    public static final ShellStats MBT_SIEGE_SHOCK_SHELL = new ShellStats(
            "mbt_siege_shock_shell",
            64.0F,
            2.75D,
            0.036D,
            0.995D,
            0.40F,
            0,
            1.0F,
            7.8F,
            1.45F,
            220,
            0x34FFB9,
            0.24F,
            ModDamageTypes.HIGH_EXPLOSIVE_SHELL,
            WeaponDamageProfile.builder()
                    .ranged()
                    .trait(WeaponTrait.ANTI_ARMORED)
                    .trait(WeaponTrait.ANTI_STRUCTURE)
                    .trait(WeaponTrait.ANTI_SHIELDED)
                    .bonus(UnitTag.STRUCTURE, 1.75F)
                    .bonus(UnitTag.ARMORED, 1.50F)
                    .bonus(UnitTag.MASSIVE, 1.40F)
                    .bonus(UnitTag.SHIELDED, 1.30F)
                    .build()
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
            Map.entry(MECH_ANTI_MATERIEL_ROUND.id(), MECH_ANTI_MATERIEL_ROUND),
            Map.entry(BASTION_RAILGUN_BEAM.id(), BASTION_RAILGUN_BEAM),
            Map.entry(BASTION_SIEGE_SHELL.id(), BASTION_SIEGE_SHELL),
            Map.entry(BASTION_SATURATION_ROCKET.id(), BASTION_SATURATION_ROCKET),
            Map.entry(BASTION_BEACON_STRIKE.id(), BASTION_BEACON_STRIKE),
            Map.entry(MBT_TWIN_CANNON_SHELL.id(), MBT_TWIN_CANNON_SHELL),
            Map.entry(MBT_SIEGE_SHOCK_SHELL.id(), MBT_SIEGE_SHOCK_SHELL)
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
                this.damageType,
                this.damageProfile
        );
    }
}

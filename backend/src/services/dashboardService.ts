import prisma from '../prisma';

export const getDashboardStats = async (tenantId: string) => {
  try {
    // 1. Basic Counts
    const [
      totalScreens,
      onlineScreens,
      deletedScreens,
      occupiedScreens,
      totalPlaylists,
      totalMedia,
      storageStats,
      recentActivity,
      mediaTypes,
    ] = await Promise.all([
      prisma.screen.count({ where: { tenantId, isDeleted: false } }),
      prisma.screen.count({ where: { tenantId, status: 'ONLINE', isDeleted: false } }),
      prisma.screen.count({ where: { tenantId, isDeleted: true } }),
      prisma.screen.count({ where: { tenantId, isDeleted: false, activePlaylistId: { not: null } } }),
      prisma.playlist.count({ where: { tenantId } }),
      prisma.mediaFile.count({ where: { tenantId } }),
      prisma.mediaFile.aggregate({ where: { tenantId }, _sum: { size: true } }),
      prisma.auditLog.findMany({
        where: { tenantId },
        take: 10,
        orderBy: { createdAt: 'desc' },
        include: {
          user: {
            select: { name: true, email: true }
          }
        }
      }),
      prisma.mediaFile.groupBy({
        by: ['mimeType'],
        where: { tenantId },
        _count: {
          _all: true
        }
      }),
    ]);

    // 2. Top Media — prefer continuous aggregate; never full-scan all PoP history
    let topMediaRaw: Array<{ mediaId: string; plays: number }> = [];
    try {
        const result: any[] = await prisma.$queryRaw`
            SELECT "mediaId", sum(play_count)::bigint as total_plays
            FROM pop_hourly_stats
            WHERE "tenantId" = ${tenantId}
            GROUP BY "mediaId"
            ORDER BY total_plays DESC
            LIMIT 5
        `;
        topMediaRaw = result.map(r => ({
            mediaId: r.mediaId,
            plays: Number(r.total_plays)
        }));
    } catch {
        // Fallback: last 7 days only (uses startedAt index / chunk pruning)
        try {
            const result: any[] = await prisma.$queryRaw`
                SELECT "mediaId", count(*)::bigint as total_plays
                FROM "ProofOfPlay"
                WHERE "tenantId" = ${tenantId}
                  AND "startedAt" >= (NOW() - INTERVAL '7 days')
                GROUP BY "mediaId"
                ORDER BY total_plays DESC
                LIMIT 5
            `;
            topMediaRaw = result.map(r => ({
                mediaId: r.mediaId,
                plays: Number(r.total_plays)
            }));
        } catch (err) {
            console.error('Error fetching top media:', err);
        }
    }

    const mediaIds = topMediaRaw.map(m => m.mediaId);
    const mediaDetails = mediaIds.length
      ? await prisma.mediaFile.findMany({
          where: { id: { in: mediaIds } },
          select: { id: true, name: true }
        })
      : [];

    const topMedia = topMediaRaw.map(item => {
      const media = mediaDetails.find((m: any) => m.id === item.mediaId);
      return {
        name: media?.name || 'Unknown',
        plays: item.plays
      };
    });

    return {
      screens: {
        total: totalScreens,
        online: onlineScreens,
        offline: totalScreens - onlineScreens,
        deleted: deletedScreens,
        occupied: occupiedScreens,
        idle: Math.max(0, totalScreens - occupiedScreens),
      },
      content: {
        playlists: totalPlaylists,
        mediaCount: totalMedia,
        storageUsed: storageStats._sum.size || 0
      },
      activity: recentActivity,
      mediaDistribution: mediaTypes.map((m: any) => ({
        type: m.mimeType,
        count: m._count._all
      })),
      topMedia
    };

  } catch (error) {
    console.error('Error in getDashboardStats:', error);
    throw error;
  }
};

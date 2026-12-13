import {Construct} from 'constructs';
import {Effect, FederatedPrincipal, OpenIdConnectProvider, PolicyStatement, Role} from "aws-cdk-lib/aws-iam";
import {CfnOutput, Duration, Stack, StackProps} from "aws-cdk-lib";

export class GithubPipelineStack extends Stack {
constructor(scope: Construct, id: string, props: StackProps) {
        super(scope, id, props);

        const provider = new OpenIdConnectProvider(this, 'GitHubProvider', {
            url: 'https://token.actions.githubusercontent.com',
            clientIds: ['sts.amazonaws.com'],
        });

        const githubRole = new Role(this, 'GitHubDeployRole', {
            roleName: 'IFRide-GitHub-Deploy-Role',
            assumedBy: new FederatedPrincipal(
                provider.openIdConnectProviderArn,
                {
                    StringEquals: {
                        'token.actions.githubusercontent.com:aud': 'sts.amazonaws.com',
                    },
                    StringLike: {
                        'token.actions.githubusercontent.com:sub': [
                            'repo:luanozn/if-ride-core:ref:refs/heads/main',
                            'repo:luanozn/if-ride-core:ref:refs/tags/*'
                        ],
                    },
                },
                'sts:AssumeRoleWithWebIdentity'
            ),
            description: 'Role para deploy automatizado via GitHub Actions',
            maxSessionDuration: Duration.hours(1)
        });

        githubRole.addToPolicy(new PolicyStatement({
            effect: Effect.ALLOW,
            actions: ['ecr:GetAuthorizationToken'],
            resources: ['*'],
        }));

        githubRole.addToPolicy(new PolicyStatement({
            effect: Effect.ALLOW,
            actions: [
                'ecr:BatchCheckLayerAvailability',
                'ecr:GetDownloadUrlForLayer',
                'ecr:BatchGetImage',
                'ecr:InitiateLayerUpload',
                'ecr:UploadLayerPart',
                'ecr:CompleteLayerUpload',
                'ecr:PutImage',
            ],
            resources: [`arn:aws:ecr:${this.region}:${this.account}:repository/if-ride-core`],
        }));

        githubRole.addToPolicy(new PolicyStatement({
            effect: Effect.ALLOW,
            actions: [
                'ec2:DescribeInstances',
                'cloudformation:DescribeStacks',
                'cloudformation:ListExports',
                'ssm:SendCommand',
                'ssm:GetCommandInvocation',
                'ssm:ListCommandInvocations',
            ],
            resources: ['*'],
        }));

        new CfnOutput(this, 'GitHubRoleArn', { value: githubRole.roleArn });
    }
}